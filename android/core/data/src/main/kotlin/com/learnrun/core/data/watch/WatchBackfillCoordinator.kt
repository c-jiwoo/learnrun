package com.learnrun.core.data.watch

import com.learnrun.core.data.health.HealthConnectPermissionStore
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.fatigue.HeartRateBackfillNotifications
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.port.RunQuery
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.watch.HeartRateReading
import com.learnrun.core.domain.watch.WatchSampleMerge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.time.Duration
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
    // 새 심박을 채워 저장했다.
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

    /** 다음 앱 실행 보충을 이번 실행에서 끝난 것으로 두면 안 되는 결과. 권한은 나중에 받을 수 있다. */
    val retryLater: Boolean
        get() = this == FAILED || this == NO_PERMISSION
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
    private val clock: Clock,
    private val recentWindow: Duration = RECENT_WINDOW,
    private val writer: WatchHeartRateWriter = WatchHeartRateWriter(runs),
) {
    suspend fun backfill(runId: RunId): BackfillOutcome {
        val run = runs.observe(runId).first() ?: return BackfillOutcome.NOT_APPLICABLE
        return backfill(run)
    }

    /** 다음 앱 실행 때 부른다. 최근 [recentWindow] 안에 끝난 워치 기록을 다시 보고, 기록별 결과를 돌려준다. */
    suspend fun backfillRecent(): Map<RunId, BackfillOutcome> {
        val since = clock.now().minus(recentWindow)
        val from = RunCalendar.localDateOf(since, clock.zoneId()).minusDays(1)
        return runs
            .observePage(RunQuery(fromLocalDate = from, limit = RECENT_LIMIT))
            .first()
            .filter { run -> run.tracking.endedAt?.let { !it.isBefore(since) } == true }
            .associate { it.id to backfill(it) }
    }

    private suspend fun backfill(run: RunRecord): BackfillOutcome {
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
        return when (
            val result =
                writer.write(run.id) { latest ->
                    val end = latest.tracking.endedAt
                    if (end == null || latest.mode !in WATCH_MODES) {
                        null
                    } else {
                        WatchSampleMerge.addHealthConnect(latest.tracking.heartRateSamples.orEmpty(), readings, latest.startedAt, end)
                    }
                }
        ) {
            is DomainResult.Success -> {
                if (result.value) {
                    notifications?.notifyStored(run.id)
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

        /** 다음 앱 실행 때 다시 볼 기간(초안 값). Health Connect는 30일 기록을 남긴다. */
        val RECENT_WINDOW: Duration = Duration.ofDays(7)

        private const val RECENT_LIMIT = 50
        private val WATCH_MODES = setOf(RunMode.PHONE_WATCH, RunMode.WATCH)
    }
}
