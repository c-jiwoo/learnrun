package com.learnrun.core.simulator.scenario

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime

/** T098: 반영 모드는 실행을 시작한 실제 시각에 끝나도록 가상 시계와 initialData 시각을 같은 Δ만큼 옮긴다(research §14). */
class ScenarioClockShiftTest {
    private val scenario = (ScenarioResources.load("normal-run") as ScenarioParseResult.Valid).scenario

    // 2026-10-29 17:30:00 KST(목요일)에 시작한다.
    private val now = Instant.parse("2026-10-29T08:30:00Z")
    private val elapsedNanos = 5_000_000_000_000L

    private fun shifted(withInitialData: Boolean = true) =
        (ScenarioClockShift.shift(scenario, now, elapsedNanos, bootCount = 7, withInitialData) as ScenarioClockShift.Result.Shifted)

    @Test
    fun `가상 시계는 시작 실제 시각에서 시나리오 길이만큼 앞에서 시작하고 부팅 횟수는 기기 값이다`() {
        val clock = shifted().scenario.clock

        assertEquals(now.minusMillis(scenario.endAtMs), clock.startedAt.toInstant())
        assertEquals(scenario.clock.zoneId, clock.zoneId)
        assertEquals(elapsedNanos - scenario.endAtMs * 1_000_000, clock.monotonicOriginNanos)
        assertEquals(7, clock.bootCount)
    }

    @Test
    fun `동의가 T 빼기 시나리오 길이보다 늦으면 동의 시각부터 시작하고 monotonic 원점도 같이 옮긴다`() {
        val consent = now.minusSeconds(10)
        val clock =
            (
                ScenarioClockShift.shift(scenario, now, elapsedNanos, bootCount = 7, shiftInitialData = false, notBefore = consent)
                    as ScenarioClockShift.Result.Shifted
            ).scenario.clock

        assertEquals(consent, clock.startedAt.toInstant())
        assertEquals(elapsedNanos - 10_000_000_000L, clock.monotonicOriginNanos)
    }

    @Test
    fun `동의가 충분히 앞이면 지금처럼 T 빼기 시나리오 길이에서 시작한다`() {
        val consent = now.minusMillis(scenario.endAtMs).minusSeconds(1)
        val clock =
            (
                ScenarioClockShift.shift(scenario, now, elapsedNanos, bootCount = 7, shiftInitialData = false, notBefore = consent)
                    as ScenarioClockShift.Result.Shifted
            ).scenario.clock

        assertEquals(now.minusMillis(scenario.endAtMs), clock.startedAt.toInstant())
        assertEquals(elapsedNanos - scenario.endAtMs * 1_000_000, clock.monotonicOriginNanos)
    }

    @Test
    fun `부팅 뒤 경과 시간이 시나리오 길이보다 짧으면 거절한다`() {
        val result = ScenarioClockShift.shift(scenario, now, scenario.endAtMs * 1_000_000 - 1, bootCount = 7, shiftInitialData = true)

        assertTrue(result is ScenarioClockShift.Result.Rejected)
    }

    @Test
    fun `initialData 시각은 같은 차이만큼 옮기고 날짜 값은 옮긴 시각과 시간대로 다시 계산한다`() {
        val result = shifted()
        val delta =
            Duration.between(
                scenario.clock.startedAt.toInstant(),
                result.scenario.clock.startedAt
                    .toInstant(),
            )
        val start = result.scenario.initialData.at("startCondition", "start")
        val originalStart = scenario.initialData.at("startCondition", "start")

        assertEquals(delta, result.delta)
        val startedAt = Instant.parse(start.string("startedAt"))
        assertEquals(Instant.parse(originalStart.string("startedAt")).plus(delta), startedAt)
        // 2026-10-29 17:04 KST 근처 → 목요일, 그 주 월요일은 10-26
        assertEquals(startedAt.atZone(scenario.clock.zoneId).toLocalDate(), LocalDate.parse(start.string("localDate")))
        assertEquals(LocalDate.parse("2026-10-26"), LocalDate.parse(start.string("belongingWeek")))

        val measurement =
            result.scenario.initialData
                .at("stage", "foundation")["measurements"]!!
                .jsonArray[0]
                .jsonObject
        val originalMeasurement =
            scenario.initialData
                .at("stage", "foundation")["measurements"]!!
                .jsonArray[0]
                .jsonObject
        assertEquals(Instant.parse(originalMeasurement.string("measuredAt")).plus(delta), Instant.parse(measurement.string("measuredAt")))
        val stage = result.scenario.initialData.at("stage", "foundation", "stage")
        assertEquals(LocalDate.parse("2026-10-26"), LocalDate.parse(stage.string("belongingWeek")))
        // ID는 그대로다. 새 ID는 앱이 복원할 때 붙인다.
        assertEquals(originalMeasurement.string("id"), measurement.string("id"))
    }

    @Test
    fun `이벤트·기대 결과 시각과 원본 시나리오는 바꾸지 않는다`() {
        val before = scenario.copy()
        val result = shifted()

        assertEquals(scenario.events, result.scenario.events)
        assertEquals(scenario.expected, result.scenario.expected)
        assertEquals(scenario.endAtMs, result.scenario.endAtMs)
        assertEquals(before, scenario)
        assertEquals(CanonicalJson.sha256(result.scenario.initialData), result.scenario.baseline.initialDataHash)
    }

    @Test
    fun `지금 계정 상태로 시작하면 initialData는 그대로 두고 시계만 옮긴다`() {
        val result = shifted(withInitialData = false)

        assertEquals(scenario.initialData, result.scenario.initialData)
        assertEquals(
            now.minusMillis(scenario.endAtMs),
            result.scenario.clock.startedAt
                .toInstant(),
        )
    }

    @Test
    fun `offset 형식 시각은 같은 offset으로 옮기고 숫자·ID·다른 문자열은 그대로 둔다`() {
        val data =
            JsonObject(
                mapOf(
                    "at" to JsonPrimitive("2026-10-20T15:00:00+09:00"),
                    "weekStart" to JsonPrimitive("2026-10-19"),
                    "id" to JsonPrimitive("00000000-0015-4000-8000-0000000000a1"),
                    "durationMs" to JsonPrimitive(1_800_000),
                    "kind" to JsonPrimitive("MAINTENANCE"),
                ),
            )

        val moved = ScenarioClockShift.shiftInitialData(data, Duration.ofDays(9).plusHours(2), scenario.clock.zoneId)

        assertEquals(OffsetDateTime.parse("2026-10-29T17:00:00+09:00"), OffsetDateTime.parse(moved.string("at")))
        assertEquals("2026-10-26", moved.string("weekStart"))
        assertEquals(data["id"], moved["id"])
        assertEquals(data["durationMs"], moved["durationMs"])
        assertEquals(data["kind"], moved["kind"])
    }

    private fun JsonObject.at(vararg keys: String): JsonObject = keys.fold(this) { node, key -> node[key]!!.jsonObject }

    private fun JsonObject.string(key: String): String = this[key]!!.jsonPrimitive.content
}
