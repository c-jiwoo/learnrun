package com.learnrun.wear.run

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.domain.watch.WatchPaceCue
import com.learnrun.core.domain.watch.WatchProtocol
import com.learnrun.core.domain.watch.WatchRunDisplaySnapshot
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
    private var latestDisplayNanos = 0L
    private var runId: RunId? = null
    private var displaySeq = 0L

    @Synchronized
    fun start(
        maxHeartRateBpm: Int? = null,
        runId: RunId? = null,
    ) {
        this.runId = runId
        displaySeq = 0
        startFailure.value = null
        latest = null
        mutable.value = WearRunUiState.PhoneWatch(null, paused = false, maxHeartRateBpm = maxHeartRateBpm?.takeIf { it > 0 })
    }

    @Synchronized
    fun sample(sample: WearSensorSample) {
        if (mutable.value == null || sample.heartRateBpm == null) return
        if (latest != null && sample.elapsedRealtimeNanos < latest!!.elapsedRealtimeNanos) return
        val now = nowNanos()
        if (sample.elapsedRealtimeNanos > now && sample.elapsedRealtimeNanos - now > MAX_FUTURE_SKEW_NANOS) {
            // 잘못된 미래 표본으로 정상 표시·후속 표본을 막지 않되 기존 값의 만료는 계속 적용한다.
            tick()
            return
        }
        latest = sample
        // 직접 센서의 미세한 시각 오차만 표시용으로 보정한다. 원본 시각과 역순 방지 기준은 유지한다.
        latestDisplayNanos = minOf(sample.elapsedRealtimeNanos, now)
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
                    now - latestDisplayNanos in 0..TrackingRuleConfig.DEFAULT.heartRateRecentMs * NANOS_PER_MS
                }?.heartRateBpm
        mutable.value =
            current.copy(
                heartRateBpm = bpm,
                heartRateTrusted = latest?.trusted == true,
                display = current.display?.takeIf { it.isFresh(now) },
            )
    }

    /** 표시로 측정을 시작하지 않는다. 이미 열린 run의 최신·유효한 값만 반영한다. */
    @Synchronized
    fun update(snapshot: WatchRunDisplaySnapshot) {
        val current = mutable.value ?: return
        if (snapshot.runId != runId || snapshot.seq <= displaySeq || snapshot.validate() is DomainResult.Failure) return
        if (!snapshot.isFresh(nowNanos())) return
        displaySeq = snapshot.seq
        mutable.value =
            current.copy(display = snapshot, paused = snapshot.state == RunSessionState.PAUSED)
    }

    /**
     * 휴대폰이 보낸 페이스 안내 신호를 진동 종류로 바꾼다(S15P31E104-622). 지금 측정 중인 run의 신호만 받는다.
     * 측정 중이 아니거나 다른 run이면 null이다. 반복 제한은 휴대폰 음성 판정이 지켰으므로 여기서 세지 않는다.
     */
    @Synchronized
    fun paceCue(cue: WatchPaceCue): WearHaptic? {
        if (mutable.value == null || runId == null || cue.runId != runId || !WatchProtocol.isCompatible(cue.protocolVersion)) return null
        return WearHaptic.of(cue.kind)
    }

    @Synchronized
    fun pause(paused: Boolean) {
        mutable.value = mutable.value?.copy(paused = paused)
    }

    @Synchronized
    fun finish() {
        runId = null
        displaySeq = 0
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

        // 실기기에서 관찰한 최대 9ms를 포함하는 잠정 허용치다. 다른 기기에서는 추가 검증이 필요하다.
        const val MAX_FUTURE_SKEW_NANOS = 10_000_000L
    }
}
