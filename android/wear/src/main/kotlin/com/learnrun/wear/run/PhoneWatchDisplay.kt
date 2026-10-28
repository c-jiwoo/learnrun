package com.learnrun.wear.run

import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.wear.sensor.WearSensorSample
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** PHONE_WATCH의 표시 상태. 기록·조작은 휴대폰이 소유한다. */
class PhoneWatchDisplay {
    private val mutable = MutableStateFlow<WearRunUiState.PhoneWatch?>(null)
    val state = mutable.asStateFlow()
    private var latest: WearSensorSample? = null

    @Synchronized
    fun start() {
        latest = null
        mutable.value = WearRunUiState.PhoneWatch(null, paused = false)
    }

    @Synchronized
    fun sample(sample: WearSensorSample) {
        if (mutable.value == null || sample.heartRateBpm == null) return
        if (latest != null && sample.elapsedRealtimeNanos < latest!!.elapsedRealtimeNanos) return
        latest = sample
        tick(sample.elapsedRealtimeNanos)
    }

    @Synchronized
    fun tick(nowNanos: Long) {
        val current = mutable.value ?: return
        val bpm =
            latest
                ?.takeIf {
                    nowNanos - it.elapsedRealtimeNanos in 0..TrackingRuleConfig.DEFAULT.heartRateRecentMs * NANOS_PER_MS
                }?.heartRateBpm
        mutable.value = current.copy(heartRateBpm = bpm)
    }

    @Synchronized
    fun pause(paused: Boolean) {
        mutable.value = mutable.value?.copy(paused = paused)
    }

    @Synchronized
    fun finish() {
        latest = null
        mutable.value = null
    }

    private companion object {
        const val NANOS_PER_MS = 1_000_000L
    }
}
