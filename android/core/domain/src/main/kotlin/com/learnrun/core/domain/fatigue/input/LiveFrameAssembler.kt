package com.learnrun.core.domain.fatigue.input

import com.learnrun.core.domain.fatigue.CadenceReading
import com.learnrun.core.domain.fatigue.FrameState
import com.learnrun.core.domain.fatigue.HeartRateReading
import com.learnrun.core.domain.fatigue.LiveRunFrame
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.tracking.ExcludedReason
import com.learnrun.core.domain.tracking.RunSample

/**
 * 006 1Hz [RunSample]을 [samplesPerFrame]개씩 묶어 5초 [LiveRunFrame]을 만든다(contracts/live-coaching.md).
 * 저장 기록 재생도 1Hz 샘플로 바꾼 뒤 이 클래스를 거쳐, 달리는 중과 같은 프레임이 나온다.
 *
 * 케이던스는 [cadenceSource]와 같은 출처만 쓴다. null이면 처음 들어온 출처로 고정한다.
 */
class LiveFrameAssembler(
    private val samplesPerFrame: Int = DEFAULT_SAMPLES_PER_FRAME,
    private var cadenceSource: CadenceSource? = null,
) {
    private val pending = mutableListOf<RunSample>()
    private var lastDistanceMeters: Double? = null
    private var dropped = false
    private val emittedHeartRateTimes = mutableSetOf<java.time.Instant>()

    init {
        require(samplesPerFrame > 0) { "samplesPerFrame > 0" }
    }

    /** 샘플을 하나 넣는다. 묶음이 차면 프레임을 돌려준다. */
    fun add(sample: RunSample): LiveRunFrame? {
        pending += sample
        return if (pending.size >= samplesPerFrame) flush() else null
    }

    /** 006 `SamplesDropped`를 받으면 부른다. 지금 묶고 있는 프레임을 dropped로 표시한다. */
    fun markDropped() {
        dropped = true
    }

    /** 남은 샘플로 프레임을 만든다. 없으면 null. 달리기가 끝날 때 부른다. */
    fun flush(): LiveRunFrame? {
        if (pending.isEmpty()) return null
        val samples = pending.toList()
        pending.clear()
        val frame = assemble(samples, dropped)
        dropped = false
        return frame
    }

    private fun assemble(
        samples: List<RunSample>,
        dropped: Boolean,
    ): LiveRunFrame {
        var routeDelta = 0.0
        var gapDistance: Double? = 0.0
        samples.forEach { sample ->
            // 출발 직후 첫 샘플은 거리 0에서 시작한다. 복구 뒤처럼 중간부터 받으면 첫 샘플 거리는 앞 몫이라 세지 않는다.
            val previous = lastDistanceMeters ?: if (sample.elapsedMs <= FIRST_SAMPLE_MS) 0.0 else sample.distanceMeters
            lastDistanceMeters = sample.distanceMeters
            if (sample.excluded) return@forEach
            routeDelta += (sample.distanceMeters - previous).coerceAtLeast(0.0)
            val gapPace = sample.liveGap?.gapPaceSecPerKm?.takeIf { it > 0 }
            gapDistance = if (gapPace == null) null else gapDistance?.plus(METERS_PER_KM / gapPace)
        }
        if (cadenceSource == null) cadenceSource = samples.firstNotNullOfOrNull { it.cadenceSource }
        val last = samples.last()
        val oldest = last.at.minusMillis(HEART_RATE_LATENESS_MS)
        emittedHeartRateTimes.removeAll { it.isBefore(oldest) }
        return LiveRunFrame(
            at = last.at,
            movingMs = last.movingMs,
            distanceMeters = last.distanceMeters,
            state = samples.maxOf { stateOf(it) },
            routeDeltaMeters = routeDelta,
            gapDistanceMeters = gapDistance,
            cadence =
                samples
                    .filter { it.cadenceSpm != null && it.cadenceSource == cadenceSource }
                    .map { CadenceReading(it.at, it.cadenceSpm!!) },
            heartRate =
                samples
                    .filter {
                        it.heartRateSource == com.learnrun.core.domain.model.run.HeartRateSource.WATCH_LIVE &&
                            it.heartRateBpm != null &&
                            it.heartRateAt?.let { at -> !at.isBefore(oldest) && !at.isAfter(last.at) } == true
                    }.filter { emittedHeartRateTimes.add(it.heartRateAt!!) }
                    .mapNotNull { sample ->
                        sample.heartRateBpm?.let { HeartRateReading(sample.heartRateAt!!, it, sample.heartRateTrusted) }
                    },
            dropped = dropped,
        )
    }

    companion object {
        const val DEFAULT_SAMPLES_PER_FRAME = 5
        const val HEART_RATE_LATENESS_MS = 30_000L
        private const val FIRST_SAMPLE_MS = 1_000L
        private const val METERS_PER_KM = 1_000.0

        fun stateOf(sample: RunSample): FrameState =
            when (sample.excludedReason) {
                null -> if (sample.excluded) FrameState.PAUSED else FrameState.RUNNING
                ExcludedReason.PAUSED_MANUAL, ExcludedReason.PAUSED_AUTO -> FrameState.PAUSED
                ExcludedReason.STOPPED_EXCLUDED -> FrameState.STOPPED_EXCLUDED
                ExcludedReason.SIGNAL_LOST -> FrameState.SIGNAL_LOST
            }
    }
}
