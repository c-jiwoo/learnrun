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

        @Synchronized
        fun install() {
            if (job?.isActive == true) return
            job =
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    coroutineScope {
                        val wakeups = Channel<Unit>(Channel.CONFLATED)
                        launch { notifications.events.collect { wakeups.trySend(Unit) } }
                        while (true) {
                            try {
                                reconcileStoredRuns()
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                logger.log(Level.WARNING, "저장된 심박 확인 실패: 다음 주기에 재시도", failure)
                            }
                            withTimeoutOrNull(RECONCILE_INTERVAL_MS) { wakeups.receive() }
                        }
                    }
                }
        }

        // DB 기록을 재처리 대상으로 삼는다. 보충 커밋 직후 종료되거나 알림이 유실돼도
        // 다음 실행·주기에 모든 페이지를 확인한다.
        private suspend fun reconcileStoredRuns() {
            var before: java.time.Instant? = null
            var beforeId: RunId? = null
            do {
                val page = runs.observePage(RunQuery(beforeStartedAt = before, limit = PAGE_SIZE, beforeId = beforeId)).first()
                for (run in page) {
                    if (run.inProgress || run.tracking.fatigueEvaluation == null) continue
                    try {
                        val result = recompute(run.id)
                        if (result is DomainResult.Failure) logger.warning("심박 재계산 대기: ${result.error}")
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        logger.log(Level.WARNING, "심박 재계산 대기", failure)
                    }
                }
                before = page.lastOrNull()?.startedAt
                beforeId = page.lastOrNull()?.id
            } while (page.size == PAGE_SIZE)
        }

        internal suspend fun recompute(runId: RunId): DomainResult<Unit> {
            repeat(3) {
                val run =
                    runs.observe(runId).first()
                        ?: return DomainResult.Failure(DomainError.Conflict("RUN_NOT_FOUND"))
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
            const val RECONCILE_INTERVAL_MS = 30_000L
        }
    }
