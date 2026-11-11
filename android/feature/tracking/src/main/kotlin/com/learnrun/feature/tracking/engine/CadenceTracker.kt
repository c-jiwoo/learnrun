package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.CadenceSample
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.HeartRateSample
import com.learnrun.core.domain.model.run.HeartRateSource
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.tracking.CadenceCalculator
import com.learnrun.core.domain.tracking.CadenceDiagnostics
import com.learnrun.core.domain.tracking.StepReading
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.domain.tracking.WatchLiveSample
import com.learnrun.core.domain.watch.HeartRatePolicy
import com.learnrun.core.domain.watch.WatchStatus
import java.time.Instant

/**
 * 엔진의 케이던스·심박 기록(FR-012~014, research 10절, T054~T056).
 * 출처는 달리기 시작 때 정하고 바꾸지 않는다. 휴대폰만이면 걸음 센서(PHONE), 휴대폰+워치면 013 실시간 값(WATCH)만 쓴다.
 * 워치가 끊긴 구간은 휴대폰 값으로 메우지 않고 비운다. 휴대폰만인데 센서·권한이 없으면 출처가 없다(null).
 * 걸음 수 누적은 워치가 보내지 않으므로 러닝 방식과 관계없이 휴대폰 걸음 센서로 센다(006 FR-012, T221).
 */
internal class CadenceTracker(
    mode: RunMode,
    private val phoneSensorAvailable: Boolean,
    private val config: TrackingRuleConfig,
    restored: Tracking?,
    stepBase: Double?,
    private val diagnostics: CadenceDiagnostics = CadenceDiagnostics(),
) {
    val source: CadenceSource? =
        when {
            mode == RunMode.PHONE_WATCH -> CadenceSource.WATCH
            mode == RunMode.PHONE && phoneSensorAvailable -> CadenceSource.PHONE
            else -> null
        }

    /** 휴대폰만인데 케이던스를 못 재는 달리기(FR-014). */
    val unavailable: Boolean = mode == RunMode.PHONE && source == null

    private val calculator = CadenceCalculator(config)
    private val keepHeartRate = mode == RunMode.PHONE_WATCH
    val samples = restored?.cadenceSamples.orEmpty().toMutableList()
    val heartRates = restored?.heartRateSamples.orEmpty().toMutableList()
    private var savedSamples = samples.size
    private var savedHeartRates = heartRates.size

    var stepCounterBase: Double? = stepBase
        private set
    private var lastSteps: Double? = null
    private var latestHeartRate: WatchLiveSample? = null
    private var latestCadence: WatchLiveSample? = null
    private var lastHeartRateNanos: Long? = null
    private var nextCadenceNanos: Long? = null

    var currentSpm: Double? = null
        private set
    var currentHeartRate: Int? = null
        private set

    var watchStatus: WatchStatus? = null
        private set

    fun onWatchStatus(status: WatchStatus) {
        if (source != CadenceSource.WATCH) return
        if (watchStatus != status) watchLinkSinceNanos = null
        watchStatus = status
    }

    /** 실제 연결 불가 상태가 [TrackingRuleConfig.watchLinkLostMs] 넘게 이어지면 실행당 한 번 안내한다. */
    var watchDisconnected = false
        private set

    // 끊김을 재기 시작한 시각. 사용자 일시정지 동안은 재지 않고 다시 달릴 때 새로 잡는다.
    private var watchLinkSinceNanos: Long? = null

    init {
        // 이어 달리기: 저장된 5초 표본으로 무효 판정 누적을 다시 세운다. 판정 제외 구간 표본은 저장하지 않아서 모두 판정에 쓴 시간이다.
        val interval = config.cadenceIntervalMs
        calculator.restore(
            samples.size * interval,
            samples.count { it.spm < config.cadenceMinSpm || it.spm > config.cadenceMaxSpm } * interval,
        )
    }

    fun onSteps(reading: StepReading) {
        if (!phoneSensorAvailable) return
        if (stepCounterBase == null) stepCounterBase = reading.totalSteps
        lastSteps = reading.totalSteps
        // 케이던스는 출처 하나만 쓴다. 워치 달리기는 걸음 수만 세고 케이던스 계산에는 넣지 않는다.
        if (source == CadenceSource.PHONE) calculator.add(reading)
    }

    fun onWatch(sample: WatchLiveSample) {
        if (source != CadenceSource.WATCH) return
        val nanos = sample.elapsedRealtimeNanos
        // null은 이번 이벤트에 없는 항목이다. 다른 센서의 최신값과 측정 시각은 유지한다.
        if ((sample.heartRateBpm ?: 0) > 0 && (latestHeartRate == null || nanos > latestHeartRate!!.elapsedRealtimeNanos)) {
            latestHeartRate = sample.copy(trusted = HeartRatePolicy.isTrusted(sample.heartRateBpm, sample.trusted))
        }
        if (sample.cadenceSpm != null && (latestCadence == null || nanos > latestCadence!!.elapsedRealtimeNanos)) latestCadence = sample
    }

    // 센서 측정 시각은 연결 판정에 쓰지 않는다. 수동 일시정지 중에는 안내 유예 시간을 세지 않는다.
    private fun trackWatchLink(
        nowNanos: Long,
        watchPaused: Boolean,
    ) {
        if (watchPaused || (watchStatus != WatchStatus.DISCONNECTED && watchStatus != WatchStatus.NOT_PAIRED)) {
            watchLinkSinceNanos = null
            return
        }
        val since = watchLinkSinceNanos ?: nowNanos.also { watchLinkSinceNanos = it }
        if (nowNanos - since > config.watchLinkLostMs * NANOS_PER_MS) watchDisconnected = true
    }

    /**
     * 1초마다 부른다. [excluded]는 일시정지·멈춤·신호 불량처럼 무효 판정에서 뺄 초다.
     * [watchPaused]는 일시정지해서 워치도 측정을 멈춘 초다. 멈춤(판정 제외)·GPS 신호 불량 중에는 워치가 계속 재므로 false다.
     */
    fun tick(
        nowNanos: Long,
        at: Instant,
        excluded: Boolean,
        watchPaused: Boolean = false,
    ) {
        currentHeartRate =
            latestHeartRate?.takeIf { nowNanos - it.elapsedRealtimeNanos in 0..config.heartRateRecentMs * NANOS_PER_MS }?.heartRateBpm
        if (source == CadenceSource.WATCH) trackWatchLink(nowNanos, watchPaused)
        recordHeartRates(nowNanos, at)
        val source = source ?: return
        val next = nextCadenceNanos ?: (nowNanos + config.cadenceIntervalMs * NANOS_PER_MS).also { nextCadenceNanos = it }
        if (nowNanos < next) return
        nextCadenceNanos = next + config.cadenceIntervalMs * NANOS_PER_MS
        if (source == CadenceSource.WATCH) diagnostics.decision(nowNanos, latestCadence?.elapsedRealtimeNanos, config.heartRateRecentMs)
        val spm =
            when (source) {
                CadenceSource.PHONE -> {
                    calculator.spmAt(nowNanos)
                }

                CadenceSource.WATCH -> {
                    latestCadence?.takeIf { nowNanos - it.elapsedRealtimeNanos in 0..config.heartRateRecentMs * NANOS_PER_MS }?.cadenceSpm
                }
            }
        currentSpm = spm
        // 워치 끊김 구간(값 없음)과 판정 제외 구간은 무효 계산에서 빠진다(FR-013).
        calculator.record(spm, config.cadenceIntervalMs, excluded)
        // 판정 제외 구간 표본은 남기지 않는다. 이어 달리기 때 저장된 표본만으로 판정 누적을 다시 세우기 때문이다.
        if (!excluded) spm?.let { samples += CadenceSample(samples.size, at, it, source) }
    }

    // 화면 값은 매초 갱신하지만 기록은 새로 받은 심박일 때만 남긴다.
    private fun recordHeartRates(
        nowNanos: Long,
        at: Instant,
    ) {
        if (!keepHeartRate) return
        val received = latestHeartRate?.takeIf { nowNanos - it.elapsedRealtimeNanos in 0..HEART_RATE_ACCEPT_NANOS } ?: return
        if (received.elapsedRealtimeNanos == lastHeartRateNanos) return
        heartRates +=
            HeartRateSample(
                heartRates.size,
                at.minusNanos(nowNanos - received.elapsedRealtimeNanos),
                checkNotNull(received.heartRateBpm),
                received.trusted,
                HeartRateSource.WATCH_LIVE,
            )
        lastHeartRateNanos = received.elapsedRealtimeNanos
    }

    /** 휴대폰 걸음 수. 휴대폰 걸음 센서·권한이 없어 값을 한 번도 받지 못했으면 null. 워치 달리기도 휴대폰 센서로 센다. */
    val stepCount: Long?
        get() {
            val base = stepCounterBase ?: return null
            val last = lastSteps ?: return 0
            return (last - base).toLong().coerceAtLeast(0)
        }

    val valid: Boolean? get() = if (source == null) null else calculator.valid

    val heartRateSamples: List<HeartRateSample>? get() = if (keepHeartRate) heartRates.toList() else null

    /** 지금까지 쌓인 표본 수. 중간 저장이 patch에 넣은 범위를 [markSaved]에 그대로 넘긴다. */
    fun saveMark(): SaveMark = SaveMark(samples.size, heartRates.size)

    fun unsavedSamples(upTo: SaveMark = saveMark()): List<CadenceSample> = samples.subList(savedSamples, upTo.samples).toList()

    fun unsavedHeartRates(upTo: SaveMark = saveMark()): List<HeartRateSample> =
        heartRates.subList(savedHeartRates, upTo.heartRates).toList()

    /** [upTo]까지 저장됐다. 저장하는 동안 더 쌓인 표본은 다음 저장에 들어간다. */
    fun markSaved(upTo: SaveMark = saveMark()) {
        savedSamples = upTo.samples
        savedHeartRates = upTo.heartRates
    }

    data class SaveMark(
        val samples: Int,
        val heartRates: Int,
    )

    private companion object {
        const val NANOS_PER_MS = 1_000_000L
        const val HEART_RATE_ACCEPT_NANOS = 30_000L * NANOS_PER_MS
    }
}
