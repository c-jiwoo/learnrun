package com.learnrun.feature.fatigue

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.fatigue.HeartRateBackfillNotifications
import com.learnrun.core.domain.fatigue.finalize.FatigueFinalCalculator
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.port.RunQuery
import com.learnrun.core.domain.port.RunRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.logging.Level
import java.util.logging.Logger
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 013 심박 보충 뒤 종료 요약의 심박 항목과 DRIFT 신호를 다시 계산한다(contracts/live-coaching.md "013 심박 보충 알림").
 *
 * - 앱 시작 때 한 번 저장된 종료 기록을 모두 확인한다. 보충 저장 직후 프로세스가 죽었거나 알림이 사라진 기록을 여기서 복구한다.
 * - 그 뒤에는 알림이 온 기록만 바로 다시 계산한다. 평소에 기록 전체를 주기적으로 다시 계산하지 않는다.
 * - 계산·저장에 실패한 기록(표본 충돌 3회 소진, 로딩·저장 실패)만 기억해 [RETRY_DELAY_MS] 뒤 다시 시도한다. 성공하면 목록에서 뺀다.
 * - 시작 확인이 페이지를 읽다 실패하면 읽은 데까지의 커서를 기억해 [RETRY_DELAY_MS] 뒤 그 지점부터 이어 확인한다.
 */
@Singleton
class HeartRateBackfillListener
    @Inject
    constructor(
        private val notifications: HeartRateBackfillNotifications,
        private val runs: RunRepository,
        private val contexts: FatigueContextLoader,
        @FatigueScope private val scope: CoroutineScope,
    ) {
        private var job: Job? = null
        private val logger = Logger.getLogger("HeartRateBackfill")

        // 다시 시도할 기록. 알림 처리와 같은 coroutine에서만 바꾼다.
        private val retries = linkedSetOf<RunId>()

        // 시작 확인 커서(마지막으로 끝낸 페이지의 시작 시각·id). 확인을 다 끝냈으면 null이다.
        private class ScanCursor(
            val before: java.time.Instant? = null,
            val beforeId: RunId? = null,
        )

        private var scan: ScanCursor? = ScanCursor()

        @Synchronized
        fun install() {
            if (job?.isActive == true) return
            job =
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    coroutineScope {
                        val notified = Channel<RunId>(Channel.UNLIMITED)
                        launch { notifications.events.collect { notified.send(it) } }
                        safely { reconcileStoredRuns() }
                        while (true) {
                            // 다시 시도할 기록도, 끝내지 못한 시작 확인도 없으면 알림만 기다린다.
                            val runId =
                                if (retries.isEmpty() && scan == null) {
                                    notified.receive()
                                } else {
                                    withTimeoutOrNull(
                                        RETRY_DELAY_MS,
                                    ) { notified.receive() }
                                }
                            if (runId != null) {
                                process(runId)
                            } else {
                                if (scan != null) safely { reconcileStoredRuns() }
                                retries.toList().also { retries.clear() }.forEach { process(it) }
                            }
                        }
                    }
                }
        }

        // 앱 시작 때 한 번. 시작 시각이 같은 기록도 id 커서로 이어 모든 페이지를 확인한다.
        // 페이지를 읽다 예외가 나면 커서가 남아 다음 시도에서 그 지점부터 이어 읽는다.
        // 페이지는 열쇠만 읽고 기록 본문은 한 건씩 읽는다. 본문 50건을 한꺼번에 올리면 기록이 많을 때 앱 시작이 메모리를 다 쓴다.
        private suspend fun reconcileStoredRuns() {
            while (true) {
                val cursor = scan ?: return
                val page =
                    runs
                        .observePageKeys(
                            RunQuery(beforeStartedAt = cursor.before, limit = PAGE_SIZE, beforeId = cursor.beforeId),
                        ).first()
                for (key in page) {
                    val run = runs.observe(key.id).first() ?: continue
                    if (run.inProgress || run.tracking.fatigueEvaluation == null) continue
                    process(run.id)
                }
                val last = page.lastOrNull()
                scan = if (page.size == PAGE_SIZE && last != null) ScanCursor(last.startedAt, last.id) else null
            }
        }

        private suspend fun process(runId: RunId) {
            val succeeded =
                safely {
                    when (val result = recompute(runId)) {
                        is DomainResult.Success -> {
                            true
                        }

                        // 지워진 기록은 다시 시도하지 않는다.
                        is DomainResult.Failure -> {
                            (result.error == DomainError.Conflict(RUN_NOT_FOUND)).also { notFound ->
                                if (!notFound) logger.warning("심박 재계산 실패: ${RETRY_DELAY_MS / 1_000}초 뒤 다시 시도 (${result.error})")
                            }
                        }
                    }
                } ?: false
            if (succeeded) retries -= runId else retries += runId
        }

        private suspend fun <T> safely(block: suspend () -> T): T? =
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                logger.log(Level.WARNING, "심박 재계산 실패", failure)
                null
            }

        internal suspend fun recompute(runId: RunId): DomainResult<Unit> {
            repeat(3) {
                val run =
                    runs.observe(runId).first()
                        ?: return DomainResult.Failure(DomainError.Conflict(RUN_NOT_FOUND))
                // 최종 판정 전 보충은 finish가 최신 심박으로 계산한다.
                val evaluation = run.tracking.fatigueEvaluation ?: return DomainResult.Success(Unit)
                val context =
                    when (val loaded = contexts.load(runId)) {
                        is DomainResult.Failure -> return loaded
                        is DomainResult.Success -> loaded.value
                    }
                val updated = FatigueFinalCalculator.recomputeHeartRateResult(run, evaluation, context)
                val drift = run.tracking.fatigueSignals.filter { it.kind == FatigueSignalKind.DRIFT }
                if (updated.evaluation == evaluation && updated.signals == drift) return DomainResult.Success(Unit)
                val saved = runs.updateFatigueHeartRate(runId, run.tracking.heartRateSamples.orEmpty(), updated.evaluation, updated.signals)
                if (saved !is DomainResult.Failure || saved.error != DomainError.Conflict("HR_SAMPLES_CHANGED")) return saved
            }
            return DomainResult.Failure(DomainError.Conflict("HR_SAMPLES_CHANGED"))
        }

        private companion object {
            const val PAGE_SIZE = 50
            const val RETRY_DELAY_MS = 30_000L
            const val RUN_NOT_FOUND = "RUN_NOT_FOUND"
        }
    }
