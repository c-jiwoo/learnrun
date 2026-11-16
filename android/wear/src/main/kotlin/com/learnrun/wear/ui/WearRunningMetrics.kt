package com.learnrun.wear.ui

import com.learnrun.core.domain.tracking.PaceState
import com.learnrun.wear.run.WearRunUiState

/** 휴대폰+워치 측정의 표시 값. 기록 엔진이나 센서 수집을 소유하지 않으며 결측을 0으로 채우지 않는다. */
internal data class WearRunningMetrics(
    val paused: Boolean,
    val elapsedMs: Long?,
    val distanceMeters: Double?,
    val currentPaceSecPerKm: Double?,
    val paceState: PaceState?,
    val heartRateBpm: Int?,
    val cadenceSpm: Double?,
    val remainingMs: Long?,
    val remainingMeters: Double?,
    val goalCompleted: Boolean,
    val progress: Float?,
    val signalLost: Boolean,
) {
    companion object {
        fun phone(state: WearRunUiState.PhoneWatch): WearRunningMetrics {
            val display = state.display
            return WearRunningMetrics(
                state.paused,
                display?.elapsedMs,
                display?.distanceMeters,
                display?.currentPaceSecPerKm,
                display?.paceState,
                state.heartRateBpm,
                display?.cadenceSpm,
                display?.remainingMs,
                display?.remainingMeters,
                display?.goalCompleted == true,
                display?.goalProgress?.toFloat(),
                display?.signalLost == true,
            )
        }
    }
}
