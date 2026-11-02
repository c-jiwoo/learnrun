package com.learnrun.wear.run

import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.wear.connection.WearStartFailure
import com.learnrun.wear.sensor.WearSensorSample
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * PHONE_WATCH의 표시 상태. 기록·조작은 휴대폰이 소유한다.
 * 심박이 유효한지는 샘플 시각이 아니라 [nowNanos](샘플과 같은 elapsedRealtime 기준)로 판단한다.
 */
class PhoneWatchDisplay(
    private val nowNanos: () -> Long,
) {
    private val mutable = MutableStateFlow<WearRunUiState.PhoneWatch?>(null)
    val state = mutable.asStateFlow()
    private val startFailure = MutableStateFlow<WearStartFailure?>(null)
    val failure = startFailure.asStateFlow()
    private var latest: WearSensorSample? = null

    @Synchronized
    fun start(maxHeartRateBpm: Int? = null) {
        startFailure.value = null
        latest = null
        mutable.value = WearRunUiState.PhoneWatch(null, paused = false, maxHeartRateBpm = maxHeartRateBpm?.takeIf { it > 0 })
    }

    @Synchronized
    fun sample(sample: WearSensorSample) {
        if (mutable.value == null || sample.heartRateBpm == null) return
        if (latest != null && sample.elapsedRealtimeNanos < latest!!.elapsedRealtimeNanos) return
        latest = sample
        // 늦게 도착한 샘플도 지금 시각으로 판정해 오래된 값을 새 값처럼 보이지 않는다.
        tick()
    }

    @Synchronized
    fun tick() {
        val current = mutable.value ?: return
        val now = nowNanos()
        val bpm =
            latest
                ?.takeIf {
                    now - it.elapsedRealtimeNanos in 0..TrackingRuleConfig.DEFAULT.heartRateRecentMs * NANOS_PER_MS
                }?.heartRateBpm
        mutable.value = current.copy(heartRateBpm = bpm, heartRateTrusted = latest?.trusted == true)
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

    @Synchronized
    fun fail(reason: WearStartFailure) {
        finish()
        startFailure.value = reason
    }

    @Synchronized
    fun clearFailure() {
        startFailure.value = null
    }

    @Synchronized
    fun startAckDelivered(delivered: Boolean) {
        mutable.value = mutable.value?.copy(startAckFailed = !delivered)
    }

    private companion object {
        const val NANOS_PER_MS = 1_000_000L
    }
}
