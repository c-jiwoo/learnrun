package com.learnrun.core.data.watch

import com.learnrun.core.data.health.HealthConnectPermissionStore
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.fatigue.HeartRateBackfillNotifications
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.UserId
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.port.RunQuery
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.watch.HeartRateReading
import com.learnrun.core.domain.watch.WatchSampleMerge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.util.logging.Logger

/** 기록 구간의 심박을 읽는 통로. 실제 구현은 [com.learnrun.core.data.health.HealthConnectHeartRateReader]다. */
fun interface HeartRateHistory {
    suspend fun read(
        from: Instant,
        to: Instant,
    ): List<HeartRateReading>
}

enum class BackfillOutcome {
    // 새 심박을 채워 저장했다. 일부 공백이 남을 수 있어 전체 보충 완료를 뜻하지 않는다.
    FILLED,

    // 공백은 있지만 새로 채울 값이 아직 없다. 나중에 다시 본다.
    NOTHING_NEW,

    NO_GAP,

    // Health Connect 심박 권한이 없어 공백을 끊김으로 둔다(US3-5).
    NO_PERMISSION,

    // 워치 기록이 아니거나 종료되지 않았거나 없다.
    NOT_APPLICABLE,

    // Health Connect 조회나 저장에 실패했다. 다음 시도에서 다시 본다.
    FAILED,
    ;

    /**
     * 이번 탐색에서 재시도가 필요한 실패 결과. 권한은 나중에 받을 수 있다.
     * 남은 공백(FILLED·NOTHING_NEW)은 [PendingHeartRateBackfillStore]가 보관해 다음 앱 복귀 때도 다시 확인하므로 실패에 넣지 않는다.
     */
    val retryLater: Boolean
        get() = this == FAILED || this == NO_PERMISSION
}

/** 앱 실행 보충 한 번의 결과. 탐색 중 계정이 바뀌어 멈췄으면 [interrupted]이고, 그때까지 본 기록만 [outcomes]에 있다. */
data class BackfillSweep(
    val outcomes: Map<RunId, BackfillOutcome>,
    val interrupted: Boolean = false,
) {
    /** 이번 탐색이 중단·실패 없이 끝났는지. 남은 심박 공백이 없다는 뜻은 아니며, 앱 복귀 재조회 간격과는 별개다. */
    val complete: Boolean
        get() = !interrupted && outcomes.values.none { it.retryLater }
}

/**
 * 종료 기록의 심박 공백을 Health Connect로 채운다(013 US3, T025). 워치 값이 있는 구간은 건드리지 않는다.
 *
 * - 종료 직후, 종료 10분 뒤 worker, 다음 앱 실행([backfillRecent])에서 부른다. 매번 공백을 다시 계산하므로 여러 번 불러도 된다.
 * - 새로 채운 값이 있을 때만 001 심박 보충 묶음으로 저장하고, 저장 뒤 008에 알린다.
 * - 기록 완료와 결과 표시는 이 보충을 기다리지 않는다. Health Connect 오류는 다음 시도로 넘긴다.
 * - 모든 시도 뒤에도 남은 공백은 그대로 "끊김"이다(US5, FR-019). 표본을 만들어 넣거나 다른 출처로 메우지 않고,
 *   케이던스도 보충하지 않는다. 008·009는 저장된 표본의 공백으로 끊긴 구간을 본다.
 */
class WatchBackfillCoordinator(
    private val runs: RunRepository,
    private val history: HeartRateHistory,
    private val permissions: HealthConnectPermissionStore,
    private val notifications: HeartRateBackfillNotifications?,
    private val pending: PendingHeartRateBackfillStore,
    private val owner: () -> UserId?,
    private val writer: WatchHeartRateWriter = WatchHeartRateWriter(runs),
) {
    suspend fun backfill(runId: RunId): BackfillOutcome {
        val account = owner() ?: return BackfillOutcome.NOT_APPLICABLE
        return backfillSafely(account, runId)
    }

    /**
     * 이름은 기존 호출 계약을 유지한다. 기간 제한 없이 모든 페이지와 보관된 대기 ID를 다시 확인한다.
     * 계정이 열려 있지 않거나 탐색 중 바뀌면 남은 기록을 보지 않고 [BackfillSweep.interrupted]로 돌려준다.
     */
    suspend fun backfillRecent(): BackfillSweep {
        val account = owner() ?: return BackfillSweep(emptyMap(), interrupted = true)
        val outcomes = linkedMapOf<RunId, BackfillOutcome>()
        val interrupted = { BackfillSweep(outcomes, interrupted = true) }
        var query = RunQuery(limit = PAGE_SIZE)
        while (true) {
            if (owner() != account) return interrupted()
            // 기록 본문은 backfillFor가 한 건씩 읽는다. 페이지는 열쇠만 읽어 기록이 많아도 한꺼번에 올리지 않는다.
            val page = runs.observePageKeys(query).first()
            if (owner() != account) return interrupted()
            for (run in page) {
                if (owner() != account) return interrupted()
                outcomes[run.id] = backfillSafely(account, run.id)
            }
            if (page.size < PAGE_SIZE) break
            val last = page.last()
            check(last.startedAt != query.beforeStartedAt || last.id != query.beforeId) { "심박 보충 페이지가 진행되지 않음" }
            query = query.copy(beforeStartedAt = last.startedAt, beforeId = last.id)
        }
        // 목록에서 삭제된 기록도 대기 목록에서 정리한다.
        for (id in pending.ids(account) - outcomes.keys) {
            if (owner() != account) return interrupted()
            outcomes[id] = backfillSafely(account, id)
        }
        return BackfillSweep(outcomes, interrupted = owner() != account)
    }

    /**
     * 기록 하나의 실패(대기 저장·기록 조회 등)가 나머지 기록 보충을 막지 않게 FAILED로 돌려준다.
     * 잠금을 두지 않아 전체 탐색 중에도 종료 직후 보충이 기다리지 않는다. 저장은 [WatchHeartRateWriter]가 직렬화하고,
     * 대기 제거는 매번 최신 기록으로 다시 판단하므로 같은 기록을 함께 보충해도 결과가 같다.
     */
    private suspend fun backfillSafely(
        account: UserId,
        runId: RunId,
    ): BackfillOutcome =
        try {
            backfillFor(account, runId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warning("심박 보충 실패: ${e.javaClass.simpleName}")
            BackfillOutcome.FAILED
        }

    private suspend fun backfillFor(
        account: UserId,
        runId: RunId,
    ): BackfillOutcome {
        if (owner() != account) return BackfillOutcome.FAILED
        val run = runs.observe(runId).first()
        if (owner() != account) return BackfillOutcome.FAILED
        if (run == null || run.userId != account || run.tracking.endedAt == null || run.mode !in WATCH_MODES) {
            pending.remove(account, runId)
            return BackfillOutcome.NOT_APPLICABLE
        }
        if (!hasGap(run)) {
            pending.remove(account, runId)
            return BackfillOutcome.NO_GAP
        }
        pending.add(account, runId)
        val outcome = backfill(run, account)
        if (owner() != account) return BackfillOutcome.FAILED
        val latest = runs.observe(runId).first()
        if (owner() == account && (latest == null || (latest.userId == account && !hasGap(latest)))) pending.remove(account, runId)
        return outcome
    }

    private fun hasGap(run: RunRecord): Boolean {
        val end = run.tracking.endedAt ?: return false
        return WatchSampleMerge.gaps(run.tracking.heartRateSamples.orEmpty(), run.startedAt, end).isNotEmpty()
    }

    private suspend fun backfill(
        run: RunRecord,
        account: UserId,
    ): BackfillOutcome {
        val endedAt = run.tracking.endedAt
        if (endedAt == null || run.mode !in WATCH_MODES) return BackfillOutcome.NOT_APPLICABLE
        val existing = run.tracking.heartRateSamples.orEmpty()
        if (WatchSampleMerge.gaps(existing, run.startedAt, endedAt).isEmpty()) return BackfillOutcome.NO_GAP
        if (permissions.refresh().heartRate != GrantState.GRANTED) return BackfillOutcome.NO_PERMISSION
        val readings =
            try {
                history.read(run.startedAt, endedAt)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warning("Health Connect 심박 조회 실패: ${e.javaClass.simpleName}")
                return BackfillOutcome.FAILED
            }
        if (owner() != account) return BackfillOutcome.FAILED
        return when (
            val result =
                writer.write(run.id) { latest ->
                    val end = latest.tracking.endedAt
                    if (owner() != account || latest.userId != account || end == null || latest.mode !in WATCH_MODES) {
                        null
                    } else {
                        WatchSampleMerge.addHealthConnect(latest.tracking.heartRateSamples.orEmpty(), readings, latest.startedAt, end)
                    }
                }
        ) {
            is DomainResult.Success -> {
                if (result.value) {
                    if (owner() == account) notifications?.notifyStored(run.id)
                    BackfillOutcome.FILLED
                } else {
                    BackfillOutcome.NOTHING_NEW
                }
            }

            is DomainResult.Failure -> {
                logger.warning("심박 보충 저장 실패: ${result.error}")
                BackfillOutcome.FAILED
            }
        }
    }

    companion object {
        private val logger = Logger.getLogger(WatchBackfillCoordinator::class.java.name)

        private const val PAGE_SIZE = 50

        // WATCH는 예전 "워치만" 기록을 읽을 때만 나온다(S15P31E104-622).
        private val WATCH_MODES = setOf(RunMode.PHONE_WATCH, RunMode.WATCH)
    }
}
