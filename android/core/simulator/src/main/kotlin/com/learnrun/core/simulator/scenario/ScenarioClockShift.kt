package com.learnrun.core.simulator.scenario

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

/**
 * 반영 모드의 가상 시작 시각 이동(T102, FR-032, research §14).
 *
 * 실행을 시작한 실제 시각 T에서 `startedAt' = T − endAtMs`로 가상 시계를 옮겨, 끝난 기록이 방금 끝난 달리기로 남게 한다.
 * monotonic 원점은 `elapsedRealtime(T) − endAtMs`, bootCount는 기기 값이다. [shiftInitialData]면 initialData의 시각을
 * 같은 Δ만큼 옮기고 날짜 값(localDate·belongingWeek 등)은 옮긴 시각과 시나리오 zoneId로 다시 계산한다.
 * events·expected의 atMs는 실행 기준 상대 시각이라 그대로이고, 원본 시나리오는 바꾸지 않는다.
 *
 * [notBefore]가 있으면 시작 시각을 그보다 앞으로 두지 않는다(T131). 서버는 동의보다 먼저 시작한 러닝에 AI 리포트를 만들지 않아
 * (`CONSENT_AGREED_AFTER_START`), 동의 직후 실행하면 `T − endAtMs`가 동의 앞이 되어 리포트를 확인할 수 없었다.
 * 이때 기록은 실제 시각보다 늦게 끝난다. monotonic 원점도 같은 만큼 옮긴다.
 */
object ScenarioClockShift {
    sealed interface Result {
        data class Shifted(
            val scenario: Scenario,
            val delta: Duration,
        ) : Result

        data class Rejected(
            val reason: String,
        ) : Result
    }

    fun shift(
        scenario: Scenario,
        now: Instant,
        elapsedRealtimeNanos: Long,
        bootCount: Int,
        shiftInitialData: Boolean,
        notBefore: Instant? = null,
    ): Result {
        val earliest = now.minusMillis(scenario.endAtMs)
        val start = if (notBefore != null && notBefore.isAfter(earliest)) notBefore else earliest
        val origin = elapsedRealtimeNanos - Duration.between(start, now).toNanos()
        if (origin < 0) return Result.Rejected("기기를 켠 지 시나리오 길이보다 짧아 가상 시계를 옮길 수 없다. 잠시 뒤 다시 시작한다")
        val zone = scenario.clock.zoneId
        val startedAt = OffsetDateTime.ofInstant(start, zone)
        val delta = Duration.between(scenario.clock.startedAt.toInstant(), startedAt.toInstant())
        val initialData = if (shiftInitialData) shiftInitialData(scenario.initialData, delta, zone) else scenario.initialData
        val shifted =
            scenario.copy(
                initialData = initialData,
                clock = ScenarioClock(startedAt, zone, origin, bootCount),
                baseline = scenario.baseline.copy(initialDataHash = CanonicalJson.sha256(initialData)),
            )
        return Result.Shifted(shifted, delta)
    }

    /** initialData 사본의 시각 문자열을 [delta]만큼 옮기고 날짜 문자열을 다시 계산한다. 숫자·ID·다른 문자열은 그대로다. */
    fun shiftInitialData(
        data: JsonObject,
        delta: Duration,
        zone: ZoneId,
    ): JsonObject = shiftObject(data, delta, zone)

    private fun shiftElement(
        key: String?,
        element: JsonElement,
        delta: Duration,
        zone: ZoneId,
    ): JsonElement =
        when (element) {
            is JsonObject -> shiftObject(element, delta, zone)
            is JsonArray -> JsonArray(element.map { shiftElement(key, it, delta, zone) })
            is JsonPrimitive -> shiftPrimitive(key, element, delta, zone)
        }

    private fun shiftObject(
        node: JsonObject,
        delta: Duration,
        zone: ZoneId,
    ): JsonObject {
        val moved = node.mapValues { (key, value) -> shiftElement(key, value, delta, zone) }.toMutableMap()
        // 시작 조건처럼 시작 시각에서 나온 날짜는 옮긴 시작 시각으로 다시 계산한다(정오 근사보다 정확하다).
        val startedAt = (moved["startedAt"] as? JsonPrimitive)?.takeIf { it.isString && INSTANT.matches(it.content) }
        if (startedAt != null) {
            val localDate = OffsetDateTime.parse(startedAt.content.replace("Z", "+00:00")).atZoneSameInstant(zone).toLocalDate()
            if (node["localDate"].isDate()) moved["localDate"] = JsonPrimitive(localDate.toString())
            if (node["belongingWeek"].isDate()) moved["belongingWeek"] = JsonPrimitive(localDate.monday().toString())
        }
        return JsonObject(moved)
    }

    private fun shiftPrimitive(
        key: String?,
        value: JsonPrimitive,
        delta: Duration,
        zone: ZoneId,
    ): JsonPrimitive {
        if (!value.isString) return value
        val text = value.content
        return when {
            INSTANT.matches(text) -> JsonPrimitive(shiftInstant(text, delta))
            DATE.matches(text) -> JsonPrimitive(shiftDate(key, LocalDate.parse(text), delta, zone).toString())
            else -> value
        }
    }

    private fun shiftInstant(
        text: String,
        delta: Duration,
    ): String =
        if (text.endsWith("Z")) {
            Instant.parse(text).plus(delta).toString()
        } else {
            OffsetDateTime.parse(text).plus(delta).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
        }

    // 시각 없이 날짜만 있는 값은 그날 정오를 옮겨 날짜를 다시 얻는다. 주 단위 값은 그 주 월요일로 맞춘다.
    private fun shiftDate(
        key: String?,
        date: LocalDate,
        delta: Duration,
        zone: ZoneId,
    ): LocalDate {
        val moved =
            date
                .atTime(LocalTime.NOON)
                .atZone(zone)
                .plus(delta)
                .toLocalDate()
        return if (key != null && (key.endsWith("Week") || key == "weekStart")) moved.monday() else moved
    }

    private fun LocalDate.monday(): LocalDate = with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    private fun JsonElement?.isDate(): Boolean = this is JsonPrimitive && isString && DATE.matches(content)

    private const val NANOS_PER_MS = 1_000_000L
    private val INSTANT = Regex("""\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(:\d{2}(\.\d+)?)?(Z|[+-]\d{2}:\d{2})""")
    private val DATE = Regex("""\d{4}-\d{2}-\d{2}""")
}
