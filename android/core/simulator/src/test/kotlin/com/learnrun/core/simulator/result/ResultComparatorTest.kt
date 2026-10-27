package com.learnrun.core.simulator.result

import com.learnrun.core.simulator.input.InputGenerator
import com.learnrun.core.simulator.scenario.EventPayload
import com.learnrun.core.simulator.scenario.RunAction
import com.learnrun.core.simulator.scenario.ScenarioFixtures
import com.learnrun.core.simulator.scenario.ScenarioParseResult
import com.learnrun.core.simulator.scenario.ScenarioParser
import com.learnrun.core.simulator.scenario.ScheduledEvent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.time.Instant

// T030: 실행 ID·실제 시각 제외, 논리 runId 대응, 지정 정밀도, 첫 불일치의 가상 시각·JSON 경로·기대/실제 값 보고.
class ResultComparatorTest {
    private fun json(text: String): JsonElement = Json.parseToJsonElement(text)

    @Test
    fun `실행 식별자와 실제 시각은 비교하지 않는다`() {
        val expected = json("""{"simulationId":"sim-a","samples":[{"atMs":1000,"realAt":"2026-10-23T01:00:00Z","distanceMeters":2.5}]}""")
        val actual = json("""{"simulationId":"sim-b","samples":[{"atMs":1000,"realAt":"2026-10-23T09:12:00Z","distanceMeters":2.5}]}""")

        assertNull(ResultComparator().firstMismatch(expected, actual))
    }

    @Test
    fun `실제 runId는 논리 ID로 바꿔 비교한다`() {
        val expected = json("""{"records":[{"runId":"record-1","kind":"RUN"}]}""")
        val actual = json("""{"records":[{"runId":"3f1c2a3b-4d5e-4f60-8a7b-9c0d1e2f3a4b","kind":"RUN"}]}""")

        assertNull(
            ResultComparator(runMapping = mapOf("3f1c2a3b-4d5e-4f60-8a7b-9c0d1e2f3a4b" to "record-1")).firstMismatch(expected, actual),
        )
        val unmapped = ResultComparator().firstMismatch(expected, actual)
        assertEquals("/records/0/runId", unmapped?.path)
    }

    @Test
    fun `소수는 키별 정밀도로 반올림해 비교하고 정수는 그대로 비교한다`() {
        val expected = json("""{"atMs":0,"lat":37.12345674,"distanceMeters":100.1234564,"heartRateBpm":150.0004,"steps":120}""")
        val withinPrecision = json("""{"atMs":0,"lat":37.12345671,"distanceMeters":100.1234561,"heartRateBpm":150.0001,"steps":120}""")

        assertNull(ResultComparator().firstMismatch(expected, withinPrecision))

        val beyondCoordinate = json("""{"atMs":0,"lat":37.1234569,"distanceMeters":100.1234564,"heartRateBpm":150.0004,"steps":120}""")
        assertEquals("/lat", ResultComparator().firstMismatch(expected, beyondCoordinate)?.path)
        val differentSteps = json("""{"atMs":0,"lat":37.12345674,"distanceMeters":100.1234564,"heartRateBpm":150.0004,"steps":121}""")
        assertEquals("/steps", ResultComparator().firstMismatch(expected, differentSteps)?.path)
        // 반올림 경계는 half-even이다. 소수 3자리에서 150.0005 → 150.000, 150.0015 → 150.002.
        assertNull(ResultComparator().firstMismatch(json("""{"heartRateBpm":150.0005}"""), json("""{"heartRateBpm":150.0}""")))
    }

    @Test
    fun `처음 다른 곳의 가상 시각·경로·기대값·실제값을 알려준다`() {
        val expected =
            json(
                """{"transitions":[{"atMs":1000,"state":"RUNNING"},{"atMs":5000,"state":"PAUSED","reason":"USER"},{"atMs":9000,"state":"FINISHED"}]}""",
            )
        val actual =
            json(
                """{"transitions":[{"atMs":1000,"state":"RUNNING"},{"atMs":5000,"state":"AUTO_PAUSED","reason":"USER"},{"atMs":9000,"state":"RUNNING"}]}""",
            )

        val mismatch = ResultComparator().firstMismatch(expected, actual)

        assertEquals(Mismatch(5000, "/transitions/1/state", JsonPrimitive("PAUSED"), JsonPrimitive("AUTO_PAUSED")), mismatch)
    }

    @Test
    fun `빠진 항목과 남는 항목도 그 시각과 경로로 알린다`() {
        val expected = json("""{"coaching":[{"atMs":1000,"phrase":"a"},{"atMs":2000,"phrase":"b"}]}""")
        val missing = json("""{"coaching":[{"atMs":1000,"phrase":"a"}]}""")
        val extraKey = json("""{"coaching":[{"atMs":1000,"phrase":"a","extra":true},{"atMs":2000,"phrase":"b"}]}""")

        val second = expected.jsonObject.getValue("coaching").jsonArray[1]
        assertEquals(Mismatch(2000, "/coaching/1", second, null), ResultComparator().firstMismatch(expected, missing))
        assertEquals(Mismatch(1000, "/coaching/0/extra", null, JsonPrimitive(true)), ResultComparator().firstMismatch(expected, extraKey))
    }

    @Test
    fun `null과 0은 다르다`() {
        val mismatch =
            ResultComparator().firstMismatch(
                json("""{"atMs":3000,"cadenceSpm":null}"""),
                json("""{"atMs":3000,"cadenceSpm":0}"""),
            )

        assertEquals("/cadenceSpm", mismatch?.path)
        assertEquals(3000L, mismatch?.atMs)
    }

    @Test
    fun `실행 로그는 sequence를 빠짐없이 매기고 가상 시각을 되돌리지 않는다`() {
        val written = mutableListOf<LogEntry>()
        val log = ExecutionLog("sim-1", realClock = { Instant.parse("2026-10-23T00:00:00Z") }, sink = { written += it })

        log.append(0, "state", JsonPrimitive("PLAYING"))
        log.append(1_000, "command", JsonPrimitive("PAUSE"))

        assertEquals(listOf(0L, 1L), log.entries.map { it.sequence })
        assertEquals(log.entries, written)
        assertEquals(1L, log.lastSequence)
        assertThrows(IllegalArgumentException::class.java) { log.append(999, "late", JsonPrimitive(true)) }
    }

    @Test
    fun `실행 로그의 입력 digest는 생성기 digest와 같다`() {
        val base = (ScenarioParser.parse(ScenarioFixtures.valid().toString()) as ScenarioParseResult.Valid).scenario
        val scenario =
            base.copy(
                endAtMs = 30_000,
                runner = base.runner.copy(fatigueCurve = base.runner.fatigueCurve.copy(enabled = false)),
                events =
                    listOf(
                        ScheduledEvent("w", 5_000, 0, 5_000, EventPayload.WatchDisconnect("w")),
                        ScheduledEvent("finish", 30_000, 0, null, EventPayload.RunCommand(RunAction.FINISH)),
                    ),
            )
        val envelopes = InputGenerator(scenario, watchEnabled = true).generateAll().flatMap { it.envelopes }
        val log = ExecutionLog("sim-1")

        envelopes.forEach { log.recordInput(it) }

        assertEquals(InputGenerator.digest(envelopes), log.inputDigest())
        // 중간에 digest를 봐도 이어서 쌓을 수 있다.
        assertEquals(log.inputDigest(), log.inputDigest())
        assertEquals(envelopes.size, log.entries.count { it.kind == ExecutionLog.INPUT_KIND })
    }
}
