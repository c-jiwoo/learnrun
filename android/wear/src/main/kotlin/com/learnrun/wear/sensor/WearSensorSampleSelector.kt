package com.learnrun.wear.sensor

import com.learnrun.core.domain.tracking.TrackingRuleConfig

/** 심박은 최근 직접 표본을 우선하고 역순·중복을 거른다. 케이던스 선택 정책에는 관여하지 않는다. */
internal class WearSensorSampleSelector {
    private var lastHeart = Long.MIN_VALUE
    private var directHeart = Long.MIN_VALUE

    @Synchronized
    fun reset() {
        lastHeart = Long.MIN_VALUE
        directHeart = Long.MIN_VALUE
    }

    /** 직접 수집이 멈추면 기존 심박의 시각 순서는 유지하면서 Health Services 우선 제외만 해제한다. */
    @Synchronized
    fun stopDirect() {
        directHeart = Long.MIN_VALUE
    }

    @Synchronized
    fun select(
        sample: WearSensorSample,
        direct: Boolean,
        nowNanos: Long,
    ): List<WearSensorSample> {
        val time = sample.elapsedRealtimeNanos
        val selected = mutableListOf<WearSensorSample>()
        val directRecent = directHeart != Long.MIN_VALUE && nowNanos >= directHeart && nowNanos - directHeart <= DIRECT_RECENT_NANOS
        if (sample.heartRateBpm != null && time > lastHeart && (direct || !directRecent)) {
            selected += sample.copy(cadenceSpm = null)
            lastHeart = time
            if (direct) directHeart = time
        }
        if (sample.cadenceSpm != null) selected += sample.copy(heartRateBpm = null)
        return selected
    }

    private companion object {
        // 화면·엔진과 같은 유효 시간이다. 직접 심박이 끊기면 기존 수집 경로를 다시 허용한다.
        val DIRECT_RECENT_NANOS = TrackingRuleConfig.DEFAULT.heartRateRecentMs * 1_000_000
    }
}
