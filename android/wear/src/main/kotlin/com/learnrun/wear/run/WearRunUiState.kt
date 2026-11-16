package com.learnrun.wear.run

import com.learnrun.core.domain.watch.HeartRatePolicy
import com.learnrun.core.domain.watch.WatchRunDisplaySnapshot
import com.learnrun.wear.connection.WearStartFailure

/** 워치 화면 상태. 기록·조작은 휴대폰이 소유하고 워치는 휴대폰+워치 측정만 한다(S15P31E104-622). */
sealed interface WearRunUiState {
    /** 측정 중이 아니다. 휴대폰에서 러닝을 시작하도록 안내한다. */
    data object Idle : WearRunUiState

    /** PHONE_WATCH 시작 요청은 받았지만 완료하지 못했다. */
    data class StartFailed(
        val reason: WearStartFailure,
    ) : WearRunUiState

    data class PhoneWatch(
        val heartRateBpm: Int?,
        val paused: Boolean,
        val startAckFailed: Boolean = false,
        val maxHeartRateBpm: Int? = null,
        val heartRateTrusted: Boolean = true,
        val display: WatchRunDisplaySnapshot? = null,
    ) : WearRunUiState {
        val heartRateProgress: Float?
            get() = HeartRatePolicy.gaugeProgress(heartRateBpm, maxHeartRateBpm, heartRateTrusted)
    }
}
