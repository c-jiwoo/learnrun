package com.learnrun.core.simulator.input

import com.learnrun.core.domain.model.run.WeatherHour
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.PressureAltitude
import com.learnrun.core.domain.tracking.StepReading
import com.learnrun.core.domain.tracking.WatchLiveSample
import com.learnrun.core.simulator.scenario.ScenarioClock
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/**
 * 생성한 입력을 006 port가 받는 값으로 바꾼다. JVM harness와 debug 앱 입력 다리가 같은 변환을 쓴다.
 * 센서 시각은 측정 시각을 시나리오 monotonic 원점 기준 elapsedRealtimeNanos로 바꾼 값이다.
 */
class DomainInputs(
    private val clock: ScenarioClock,
) {
    fun nanosAt(atMs: Long): Long = clock.monotonicOriginNanos + atMs * NANOS_PER_MS

    fun location(envelope: InputEnvelope): LocationFix? =
        (envelope.value as? InputValue.Location)?.let {
            LocationFix(
                elapsedRealtimeNanos = nanosAt(envelope.measuredAtMs),
                latitude = it.lat,
                longitude = it.lon,
                altitudeMeters = it.altitudeMeters,
                accuracyMeters = it.accuracyMeters,
                speedMps = it.speedMps,
            )
        }

    fun steps(envelope: InputEnvelope): StepReading? =
        (envelope.value as? InputValue.Steps)?.let { StepReading(nanosAt(envelope.measuredAtMs), it.totalSteps.toDouble()) }

    fun pressure(envelope: InputEnvelope): PressureAltitude? =
        (envelope.value as? InputValue.Pressure)?.let { PressureAltitude(nanosAt(envelope.measuredAtMs), it.altitudeMeters) }

    /** 워치 심박은 정수 bpm으로 보낸다(013 port). */
    fun watch(envelope: InputEnvelope): WatchLiveSample? =
        (envelope.value as? InputValue.Watch)?.let {
            WatchLiveSample(
                elapsedRealtimeNanos = nanosAt(envelope.measuredAtMs),
                cadenceSpm = it.cadenceSpm,
                heartRateBpm = it.heartRateBpm.roundToInt(),
                trusted = !envelope.fault,
            )
        }

    fun battery(envelope: InputEnvelope): Int? = (envelope.value as? InputValue.Battery)?.percent

    /** 지금 시각이 든 한 시간 칸의 바람. 맞바람 판정은 시간 칸으로 날씨를 찾는다. */
    fun weather(envelope: InputEnvelope): List<WeatherHour>? =
        (envelope.value as? InputValue.Wind)?.let {
            val hour =
                clock.startedAt
                    .toInstant()
                    .plusMillis(envelope.measuredAtMs)
                    .truncatedTo(ChronoUnit.HOURS)
            listOf(WeatherHour(at = hour, windSpeedMps = it.mps, windDirectionDegrees = it.fromDegrees))
        }

    private companion object {
        const val NANOS_PER_MS = 1_000_000L
    }
}
