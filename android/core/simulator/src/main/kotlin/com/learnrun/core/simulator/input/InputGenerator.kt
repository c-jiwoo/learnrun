package com.learnrun.core.simulator.input

import com.learnrun.core.simulator.course.CourseTrack
import com.learnrun.core.simulator.course.offsetBy
import com.learnrun.core.simulator.event.EventSchedule
import com.learnrun.core.simulator.random.DeterministicNoise
import com.learnrun.core.simulator.runner.RunnerModel
import com.learnrun.core.simulator.scenario.CanonicalJson
import com.learnrun.core.simulator.scenario.EventPayload
import com.learnrun.core.simulator.scenario.OverrideField
import com.learnrun.core.simulator.scenario.Scenario
import com.learnrun.core.simulator.scenario.ScheduledEvent
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.math.BigDecimal
import java.math.RoundingMode

enum class InputSource { PHONE, WATCH, SIMULATOR }

enum class InputChannel { LOCATION, STEPS, PRESSURE, WATCH, PHONE_BATTERY, WATCH_BATTERY, WIND }

/** 공급하는 값. null 값은 누락이라 0과 다르다. */
sealed interface InputValue {
    data class Location(
        val lat: Double,
        val lon: Double,
        val altitudeMeters: Double,
        val accuracyMeters: Double,
        val speedMps: Double,
    ) : InputValue

    data class Steps(
        val totalSteps: Long,
    ) : InputValue

    /** 기압 고도. 앱 port처럼 시작 GNSS 고도에 맞춘 값이라 코스 고도를 그대로 쓴다. */
    data class Pressure(
        val altitudeMeters: Double,
    ) : InputValue

    data class Watch(
        val heartRateBpm: Double,
        val cadenceSpm: Double,
    ) : InputValue

    data class Battery(
        val percent: Int,
    ) : InputValue

    /** 코스 구간의 바람. 구간이 없으면 무풍이다. */
    data class Wind(
        val fromDegrees: Double,
        val mps: Double,
    ) : InputValue
}

/**
 * 입력 한 건(data-model 5절). 측정 시각과 도착 시각을 나눈다. 워치 재연결 때 넘기는 값은 측정 시각이 도착 시각보다 앞선다.
 * [value]가 null이면 [missingReason]이 있다.
 */
data class InputEnvelope(
    val source: InputSource,
    val channel: InputChannel,
    val sampleIndex: Long,
    val measuredAtMs: Long,
    val arrivedAtMs: Long,
    val sequence: Long,
    val value: InputValue?,
    val missingReason: String?,
    val fault: Boolean,
)

/** 한 입력 시각에 처리한 이벤트와 만든 입력. */
data class InputTick(
    val atMs: Long,
    val occurrences: List<EventSchedule.Occurrence>,
    val envelopes: List<InputEnvelope>,
)

/**
 * 시나리오로 입력 간격마다 위치·걸음·기압·워치 입력을 만든다. 같은 시나리오·seed·조작 이력이면 같은 입력이 나온다.
 *
 * 한 입력 시각에서는 그 사이의 이벤트를 시각 순서로 적용하며 러너 이동을 이벤트 시각마다 끊어 적분한 뒤 입력을 만든다.
 * GPS 끊김에도 실제 코스 위치는 계속 나아간다. 채널별 sampleIndex는 누락과 무관하게 입력 시각마다 하나씩 늘어 오차 난수가 바뀌지 않는다.
 * 워치 연결이 끊긴 동안 측정한 값은 쌓아 두었다가 재연결한 시각에 측정 시각 그대로 넘긴다. 방전 중에는 측정값이 없다.
 */
class InputGenerator(
    private val scenario: Scenario,
    private val watchEnabled: Boolean,
) {
    val track = CourseTrack(scenario.course)
    val runner = RunnerModel(scenario.runner)
    val schedule = EventSchedule(scenario.events)

    private var cursorMs = 0L
    private var nextTickMs: Long? = 0L
    private var sampleIndex = 0L
    private var sequence = 0L
    private val faultFields = mutableSetOf<OverrideField>()
    private val watchBuffer = mutableListOf<Pair<Long, InputValue.Watch>>()
    private var lastPhoneBattery: Int? = null
    private var lastWatchBattery: Int? = null
    private var lastWind: InputValue.Wind? = null

    /** 실시간 조작. 다음 입력 시각부터 반영한다. */
    fun addEvent(event: ScheduledEvent) = schedule.add(event)

    /** 다음 입력 시각. endAtMs를 지나면 null이다. */
    fun nextTickMs(): Long? = nextTickMs

    /** 다음 입력 시각의 입력을 만든다. 끝났으면 null이다. */
    fun step(): InputTick? {
        val atMs = nextTickMs ?: return null
        val occurrences = schedule.advanceTo(atMs)
        occurrences.forEach { occurrence ->
            advanceRunner(occurrence.atMs)
            if (occurrence.kind == EventSchedule.Kind.STARTED) applyToRunner(occurrence.event.payload)
        }
        advanceRunner(atMs)
        val envelopes = envelopesAt(atMs)
        sampleIndex++
        nextTickMs = (atMs + scenario.inputIntervalMs).takeIf { it <= scenario.endAtMs }
        return InputTick(atMs, occurrences, envelopes)
    }

    /** 끝까지 만든다. JVM 재생과 입력 digest 계산에 쓴다. */
    fun generateAll(): List<InputTick> = generateSequence { step() }.toList()

    private fun advanceRunner(toMs: Long) {
        if (toMs <= cursorMs) return
        runner.advance(cursorMs, toMs)
        cursorMs = toMs
        if (track.positionAt(runner.trueDistanceMeters).finished) runner.stop()
    }

    private fun applyToRunner(payload: EventPayload) {
        if (payload is EventPayload.RunnerOverride) {
            if (payload.fault && payload.value != null) faultFields += payload.field else faultFields -= payload.field
        }
        runner.apply(payload)
    }

    private fun envelopesAt(atMs: Long): List<InputEnvelope> {
        val out = mutableListOf<InputEnvelope>()
        val state = schedule.state
        val position = track.positionAt(runner.trueDistanceMeters)
        val values = runner.valuesAt(atMs)
        val section = position.section

        // 위치: 실제 위치에 구간 오차를 더한다. 이벤트·구간 GPS 끊김이면 누락이다.
        val gpsOutage = !state.gpsAvailable || section?.gpsOutage == true
        val location =
            if (gpsOutage) {
                null
            } else {
                val error = section?.gpsErrorMeters ?: 0.0
                val offset = DeterministicNoise.gpsOffsetMeters(scenario.seed, sampleIndex, error)
                val (lat, lon) = position.offsetBy(offset.eastMeters, offset.northMeters)
                InputValue.Location(lat, lon, position.altitudeMeters, maxOf(error, MIN_ACCURACY_METERS), values.speedMps)
            }
        out += envelope(InputSource.PHONE, InputChannel.LOCATION, atMs, atMs, location, if (gpsOutage) "GPS_OUTAGE" else null)
        out += envelope(InputSource.PHONE, InputChannel.STEPS, atMs, atMs, InputValue.Steps(runner.totalSteps), null)
        out += envelope(InputSource.PHONE, InputChannel.PRESSURE, atMs, atMs, InputValue.Pressure(position.altitudeMeters), null)

        if (watchEnabled) watchEnvelopes(atMs, state.watchMeasuring, state.watchConnected, values.heartRateBpm, values.cadenceSpm, out)

        if (state.phoneBatteryPercent != lastPhoneBattery) {
            lastPhoneBattery = state.phoneBatteryPercent
            out += envelope(InputSource.PHONE, InputChannel.PHONE_BATTERY, atMs, atMs, InputValue.Battery(state.phoneBatteryPercent), null)
        }
        if (watchEnabled && state.watchBatteryPercent != lastWatchBattery) {
            lastWatchBattery = state.watchBatteryPercent
            out += envelope(InputSource.WATCH, InputChannel.WATCH_BATTERY, atMs, atMs, InputValue.Battery(state.watchBatteryPercent), null)
        }
        val wind = InputValue.Wind(section?.windFromDegrees ?: 0.0, section?.windMps ?: 0.0)
        if (wind != lastWind) {
            lastWind = wind
            out += envelope(InputSource.SIMULATOR, InputChannel.WIND, atMs, atMs, wind, null)
        }
        return out
    }

    private fun watchEnvelopes(
        atMs: Long,
        measuring: Boolean,
        connected: Boolean,
        heartRate: Double,
        cadence: Double,
        out: MutableList<InputEnvelope>,
    ) {
        if (connected && watchBuffer.isNotEmpty()) {
            // 재연결: 끊긴 동안 측정한 값을 측정 시각 그대로, 지금 도착한 값으로 넘긴다.
            watchBuffer.forEach { (measuredAt, value) ->
                out +=
                    envelope(InputSource.WATCH, InputChannel.WATCH, measuredAt, atMs, value, null, watchSampleIndex(measuredAt))
            }
            watchBuffer.clear()
        }
        if (!measuring) {
            out += envelope(InputSource.WATCH, InputChannel.WATCH, atMs, atMs, null, "WATCH_BATTERY_EMPTY")
            return
        }
        val value = InputValue.Watch(heartRate, cadence)
        if (connected) out += envelope(InputSource.WATCH, InputChannel.WATCH, atMs, atMs, value, null) else watchBuffer += atMs to value
    }

    private fun watchSampleIndex(measuredAtMs: Long): Long = measuredAtMs / scenario.inputIntervalMs

    private fun envelope(
        source: InputSource,
        channel: InputChannel,
        measuredAtMs: Long,
        arrivedAtMs: Long,
        value: InputValue?,
        missingReason: String?,
        index: Long = sampleIndex,
    ) = InputEnvelope(
        source = source,
        channel = channel,
        sampleIndex = index,
        measuredAtMs = measuredAtMs,
        arrivedAtMs = arrivedAtMs,
        sequence = sequence++,
        value = value,
        missingReason = missingReason,
        fault =
            when (channel) {
                InputChannel.WATCH -> OverrideField.HEART_RATE in faultFields || OverrideField.CADENCE in faultFields
                InputChannel.LOCATION -> OverrideField.PACE in faultFields
                InputChannel.STEPS -> OverrideField.CADENCE in faultFields
                else -> false
            } && value != null,
    )

    companion object {
        /** 오차를 지정하지 않은 구간의 fix 정확도(m). 위치 값은 바꾸지 않고 정확도 표시에만 쓴다. */
        const val MIN_ACCURACY_METERS = 3.0

        /** 정규화 입력 배열의 SHA-256(expected.inputDigest). 숫자는 scenario-format 정밀도로 half-even 반올림한다. */
        fun digest(envelopes: List<InputEnvelope>): String = CanonicalJson.sha256(JsonArray(envelopes.map { normalized(it) }))

        fun normalized(envelope: InputEnvelope): JsonObject =
            JsonObject(
                mapOf(
                    "source" to JsonPrimitive(envelope.source.name),
                    "channel" to JsonPrimitive(envelope.channel.name),
                    "sampleIndex" to JsonPrimitive(envelope.sampleIndex),
                    "measuredAtMs" to JsonPrimitive(envelope.measuredAtMs),
                    "arrivedAtMs" to JsonPrimitive(envelope.arrivedAtMs),
                    "sequence" to JsonPrimitive(envelope.sequence),
                    "value" to (envelope.value?.let(::normalizedValue) ?: JsonNull),
                    "missingReason" to (envelope.missingReason?.let(::JsonPrimitive) ?: JsonNull),
                    "fault" to JsonPrimitive(envelope.fault),
                ),
            )

        private fun normalizedValue(value: InputValue): JsonElement =
            when (value) {
                is InputValue.Location -> {
                    obj(
                        "lat" to round(value.lat, COORDINATE_SCALE),
                        "lon" to round(value.lon, COORDINATE_SCALE),
                        "altitudeMeters" to round(value.altitudeMeters, MEASURE_SCALE),
                        "accuracyMeters" to round(value.accuracyMeters, MEASURE_SCALE),
                        "speedMps" to round(value.speedMps, MEASURE_SCALE),
                    )
                }

                is InputValue.Steps -> {
                    obj("totalSteps" to JsonPrimitive(value.totalSteps))
                }

                is InputValue.Pressure -> {
                    obj("altitudeMeters" to round(value.altitudeMeters, MEASURE_SCALE))
                }

                is InputValue.Watch -> {
                    obj(
                        "heartRateBpm" to round(value.heartRateBpm, BODY_SCALE),
                        "cadenceSpm" to round(value.cadenceSpm, BODY_SCALE),
                    )
                }

                is InputValue.Battery -> {
                    obj("percent" to JsonPrimitive(value.percent))
                }

                is InputValue.Wind -> {
                    obj("fromDegrees" to round(value.fromDegrees, MEASURE_SCALE), "mps" to round(value.mps, MEASURE_SCALE))
                }
            }

        private fun obj(vararg entries: Pair<String, JsonElement>) = JsonObject(mapOf(*entries))

        private fun round(
            value: Double,
            scale: Int,
        ): JsonPrimitive = JsonPrimitive(BigDecimal(value).setScale(scale, RoundingMode.HALF_EVEN))

        const val COORDINATE_SCALE = 7
        const val MEASURE_SCALE = 6
        const val BODY_SCALE = 3
    }
}
