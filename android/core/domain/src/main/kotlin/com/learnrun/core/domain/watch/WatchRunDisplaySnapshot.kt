package com.learnrun.core.domain.watch

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validated
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.tracking.PaceState
import com.learnrun.core.domain.tracking.RunSessionState

/** PHONE_WATCH 표시 전용 값. 생성 시각은 시각 보정된 워치 단조 시각이며 기록·명령 ACK와 분리한다. */
data class WatchRunDisplaySnapshot(
    val runId: RunId,
    val seq: Long,
    val watchGeneratedAtNanos: Long,
    val state: RunSessionState,
    val elapsedMs: Long,
    val distanceMeters: Double,
    val currentPaceSecPerKm: Double?,
    val paceState: PaceState?,
    val cadenceSpm: Double?,
    val remainingMs: Long?,
    val remainingMeters: Double?,
    val goalCompleted: Boolean,
    val goalProgress: Double?,
    val signalLost: Boolean,
    override val protocolVersion: String = WatchProtocol.VERSION,
) : WatchMessage {
    fun validate(): DomainResult<WatchRunDisplaySnapshot> =
        validated {
            with(WatchProtocol) { protocolVersion(protocolVersion) }
            atLeast(seq, 1, "seq")
            atLeast(watchGeneratedAtNanos, 0, "watchGeneratedAtNanos")
            check(state == RunSessionState.RUNNING || state == RunSessionState.PAUSED, "state", ValidationCodes.NOT_ALLOWED)
            atLeast(elapsedMs, 0, "elapsedMs")
            number(distanceMeters, "distanceMeters", min = 0.0)
            number(currentPaceSecPerKm, "currentPaceSecPerKm", exclusiveMin = 0.0)
            number(cadenceSpm, "cadenceSpm", min = 0.0)
            atLeast(remainingMs, 0, "remainingMs")
            number(remainingMeters, "remainingMeters", min = 0.0)
            number(goalProgress, "goalProgress", range = 0.0..1.0)
        }

    /** 잠정 5초 만료·1초 시각 보정 오차. 실기기 지연 측정 뒤 조정한다. */
    fun isFresh(watchNowNanos: Long): Boolean = watchNowNanos - watchGeneratedAtNanos in -FUTURE_TOLERANCE_NANOS..FRESHNESS_NANOS

    companion object {
        const val FRESHNESS_NANOS = 5_000_000_000L
        const val FUTURE_TOLERANCE_NANOS = 1_000_000_000L
    }
}
