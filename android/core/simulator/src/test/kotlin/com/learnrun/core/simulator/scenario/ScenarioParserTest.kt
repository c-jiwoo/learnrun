package com.learnrun.core.simulator.scenario

import com.learnrun.core.simulator.scenario.ScenarioFixtures.END_AT_MS
import com.learnrun.core.simulator.scenario.ScenarioFixtures.event
import com.learnrun.core.simulator.scenario.ScenarioFixtures.finish
import com.learnrun.core.simulator.scenario.ScenarioFixtures.obj
import com.learnrun.core.simulator.scenario.ScenarioFixtures.section
import com.learnrun.core.simulator.scenario.ScenarioFixtures.with
import com.learnrun.core.simulator.scenario.ScenarioFixtures.withEvents
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

// T016: scenario-format 1.0.0. 오류는 항목별 {path, code, message}로 모두 돌려주고 일부만 받아들이지 않는다.
class ScenarioParserTest {
    private fun parse(
        json: JsonObject,
        baseline: ExpectedBaseline? = null,
    ) = ScenarioParser.parse(json.toString(), baseline)

    private fun errorsOf(
        json: JsonObject,
        baseline: ExpectedBaseline? = null,
    ): List<ScenarioError> {
        val result = parse(json, baseline)
        assertTrue(result is ScenarioParseResult.Invalid, "거절돼야 한다: $result")
        return (result as ScenarioParseResult.Invalid).errors
    }

    private fun List<ScenarioError>.assertHas(
        path: String,
        code: ScenarioErrorCode,
    ) = assertTrue(any { it.path == path && it.code == code }, "$path $code 오류가 없다: $this")

    @Test
    fun `계약을 모두 지킨 시나리오를 읽는다`() {
        val result = parse(ScenarioFixtures.valid())

        assertTrue(result is ScenarioParseResult.Valid, "$result")
        val scenario = (result as ScenarioParseResult.Valid).scenario
        assertEquals(1L, scenario.seed)
        assertEquals(1_000_000_000_000L, scenario.clock.monotonicOriginNanos)
        assertEquals(END_AT_MS, scenario.endAtMs)
        assertEquals(listOf("a", "b"), scenario.course.sections.map { it.sectionId })
        assertEquals(EventPayload.RunCommand(RunAction.FINISH), scenario.events.last().payload)
        assertEquals(Capability.REQUIRED, scenario.capabilities[Feature.TRACKING])
        // 코스 길이는 파일 값이 아니라 점으로 다시 계산한다.
        assertEquals(ScenarioParser.lapDistanceMeters(scenario.course.points), scenario.course.totalDistanceMeters)
        assertTrue(scenario.course.totalDistanceMeters in 1700.0..1800.0)
    }

    @ParameterizedTest
    @ValueSource(strings = ["scenarioId", "seed", "clock", "runner", "course", "events", "capabilities", "expected", "initialData"])
    fun `필수 필드가 없으면 그 경로로 거절한다`(field: String) {
        errorsOf(ScenarioFixtures.valid().with(field, null)).assertHas("$.$field", ScenarioErrorCode.MISSING_FIELD)
    }

    @Test
    fun `안쪽 필수 필드도 경로로 알린다`() {
        val errors = errorsOf(ScenarioFixtures.valid().with("runner.overrides.cadence", null).with("clock.zoneId", null))

        errors.assertHas("$.runner.overrides.cadence", ScenarioErrorCode.MISSING_FIELD)
        errors.assertHas("$.clock.zoneId", ScenarioErrorCode.MISSING_FIELD)
    }

    @Test
    fun `종료 시각이 없으면 거절한다`() {
        errorsOf(ScenarioFixtures.valid().with("endAtMs", null)).assertHas("$.endAtMs", ScenarioErrorCode.MISSING_FIELD)
    }

    @Test
    fun `종료 시각의 종료 명령이 없으면 거절한다`() {
        val withoutFinish = ScenarioFixtures.valid().withEvents()
        errorsOf(withoutFinish).assertHas("$.events", ScenarioErrorCode.MISSING_FINISH)

        // 종료 시각보다 앞선 FINISH만 있어도 끝까지 갔을 때 멈출 명령이 없다.
        val earlyFinish = ScenarioFixtures.valid().withEvents(finish(atMs = END_AT_MS - 1))
        errorsOf(earlyFinish).assertHas("$.events", ScenarioErrorCode.MISSING_FINISH)
    }

    @Test
    fun `같은 시각에 order가 겹치면 거절한다`() {
        val json =
            ScenarioFixtures.valid().withEvents(
                event("b1", 60_000, 1, "BATTERY") { obj("target" to JsonPrimitive("PHONE"), "percent" to JsonPrimitive(50)) },
                event("b2", 60_000, 1, "BATTERY") { obj("target" to JsonPrimitive("WATCH"), "percent" to JsonPrimitive(40)) },
                finish(),
            )

        errorsOf(json).assertHas("$.events[1].order", ScenarioErrorCode.DUPLICATE_ORDER)
    }

    @Test
    fun `이벤트 배열이 시각·order 순서가 아니면 거절한다`() {
        val json =
            ScenarioFixtures.valid().withEvents(
                event("m2", 120_000, 0, "MOVEMENT") { obj("state" to JsonPrimitive("WALK")) },
                event("m1", 60_000, 0, "MOVEMENT") { obj("state" to JsonPrimitive("RUN")) },
                finish(),
            )

        errorsOf(json).assertHas("$.events[1]", ScenarioErrorCode.EVENT_ORDER)
    }

    @Test
    fun `겹치는 코스 구간은 거절하고 맞닿은 구간의 고도가 다르면 거절한다`() {
        val overlapping =
            buildJsonArray {
                add(section("a", 0.0, 600.0))
                add(section("b", 500.0, 1000.0))
            }
        errorsOf(ScenarioFixtures.valid().with("course.sections", overlapping))
            .assertHas("$.course.sections[1]", ScenarioErrorCode.OVERLAPPING_SECTION)

        val altitudeJump =
            buildJsonArray {
                add(section("a", 0.0, 500.0, toAltitude = 12.0))
                add(section("b", 500.0, 1000.0, fromAltitude = 15.0))
            }
        errorsOf(ScenarioFixtures.valid().with("course.sections", altitudeJump))
            .assertHas("$.course.sections[1]", ScenarioErrorCode.ALTITUDE_MISMATCH)
    }

    @Test
    fun `구간이 한 바퀴 길이를 넘으면 거절한다`() {
        val beyond = buildJsonArray { add(section("a", 0.0, 5_000.0)) }

        errorsOf(ScenarioFixtures.valid().with("course.sections", beyond)).assertHas("$.course.sections[0]", ScenarioErrorCode.OUT_OF_RANGE)
    }

    @Test
    fun `파일 크기 상한을 넘으면 읽기 전에 거절한다`() {
        val padding = "x".repeat(ScenarioParser.MAX_BYTES)
        val errors = errorsOf(ScenarioFixtures.valid().with("name", JsonPrimitive(padding)))

        assertEquals(listOf(ScenarioErrorCode.SIZE_LIMIT), errors.map { it.code })
    }

    @Test
    fun `이벤트 개수 상한을 넘으면 거절한다`() {
        val many =
            (0..ScenarioParser.MAX_EVENTS).map { i ->
                event("m$i", i.toLong(), 0, "MOVEMENT") { obj("state" to JsonPrimitive("RUN")) }
            }

        errorsOf(ScenarioFixtures.valid().withEvents(*many.toTypedArray())).assertHas("$.events", ScenarioErrorCode.SIZE_LIMIT)
    }

    @Test
    fun `initialData가 baseline 해시와 다르면 거절한다`() {
        val changed = ScenarioFixtures.initialData.with("startCondition", obj("mode" to JsonPrimitive("PHONE_WATCH")))

        errorsOf(ScenarioFixtures.valid().with("initialData", changed))
            .assertHas("$.baseline.initialDataHash", ScenarioErrorCode.BASELINE_MISMATCH)
    }

    @Test
    fun `앱 기준 버전과 다르면 거절한다`() {
        val app = ExpectedBaseline(appVersion = "1.0.1-debug", ruleVersions = mapOf("tracking" to "006-2"))
        val errors = errorsOf(ScenarioFixtures.valid(), app)

        errors.assertHas("$.baseline.appVersion", ScenarioErrorCode.BASELINE_MISMATCH)
        errors.assertHas("$.baseline.ruleVersions", ScenarioErrorCode.BASELINE_MISMATCH)

        val same = ExpectedBaseline(appVersion = "1.0.0-debug", ruleVersions = mapOf("tracking" to "006-1"))
        assertTrue(parse(ScenarioFixtures.valid(), same) is ScenarioParseResult.Valid)
    }

    @Test
    fun `모르는 버전·미지 필드·중복 키·비유한 숫자를 거절한다`() {
        errorsOf(ScenarioFixtures.valid().with("schemaVersion", JsonPrimitive("1.1.0")))
            .assertHas("$.schemaVersion", ScenarioErrorCode.VERSION_UNSUPPORTED)
        errorsOf(ScenarioFixtures.valid().with("runner.speedBoost", JsonPrimitive(2)))
            .assertHas("$.runner.speedBoost", ScenarioErrorCode.UNKNOWN_FIELD)

        val text = ScenarioFixtures.valid().toString()
        val duplicated = text.replaceFirst("\"name\":\"정상 달리기\"", "\"name\":\"정상 달리기\",\"name\":\"두 번째\"")
        val duplicateErrors = (ScenarioParser.parse(duplicated) as ScenarioParseResult.Invalid).errors
        duplicateErrors.assertHas("$.name", ScenarioErrorCode.DUPLICATE_KEY)

        val huge = text.replaceFirst("\"basePaceSecPerKm\":360.0", "\"basePaceSecPerKm\":1e400")
        (
            ScenarioParser.parse(
                huge,
            ) as ScenarioParseResult.Invalid
        ).errors.assertHas("$.runner.basePaceSecPerKm", ScenarioErrorCode.INVALID_VALUE)
    }

    @Test
    fun `오류를 한 번에 모두 돌려준다`() {
        val json =
            ScenarioFixtures
                .valid()
                .with("initialSpeed", JsonPrimitive(5))
                .with("runner.baseHeartRateBpm", JsonPrimitive(200.0))
                .with("course.repeatCount", JsonPrimitive(2))
        val errors = errorsOf(json)

        errors.assertHas("$.initialSpeed", ScenarioErrorCode.OUT_OF_RANGE)
        errors.assertHas("$.runner.baseHeartRateBpm", ScenarioErrorCode.OUT_OF_RANGE)
        // 2회 이상 반복은 폐경로만 된다.
        errors.assertHas("$.course.repeatCount", ScenarioErrorCode.INVALID_VALUE)
    }

    @Test
    fun `지속 이벤트는 durationMs가 있어야 하고 끝나지 않은 끊김만 끝낼 수 있다`() {
        val missingDuration =
            ScenarioFixtures.valid().withEvents(
                event("gps-1", 60_000, 0, "GPS_OUTAGE") { obj("outageId" to JsonPrimitive("gps-1")) },
                finish(),
            )
        errorsOf(missingDuration).assertHas("$.events[0].durationMs", ScenarioErrorCode.MISSING_FIELD)

        val unknownEnd =
            ScenarioFixtures.valid().withEvents(
                event("end", 60_000, 0, "OUTAGE_END") { obj("outageId" to JsonPrimitive("nope")) },
                finish(),
            )
        errorsOf(unknownEnd).assertHas("$.events[0].payload.outageId", ScenarioErrorCode.UNKNOWN_OUTAGE)
    }

    @Test
    fun `정상 값이 아닌 override는 fault 표시가 있어야 한다`() {
        fun override(fault: Boolean) =
            ScenarioFixtures.valid().withEvents(
                event("hr", 60_000, 0, "RUNNER_OVERRIDE") {
                    obj("field" to JsonPrimitive("heartRate"), "value" to JsonPrimitive(0.0), "fault" to JsonPrimitive(fault))
                },
                finish(),
            )

        errorsOf(override(fault = false)).assertHas("$.events[0].payload.value", ScenarioErrorCode.OUT_OF_RANGE)
        assertTrue(parse(override(fault = true)) is ScenarioParseResult.Valid)
    }

    @Test
    fun `지난 시각부터 시작하는 피로 곡선 변경은 거절한다`() {
        val json =
            ScenarioFixtures.valid().withEvents(
                event("curve", 600_000, 0, "FATIGUE_CURVE") {
                    obj("curve" to ScenarioFixtures.fatigueCurve(enabled = true, startAtMs = 300_000))
                },
                finish(),
            )

        errorsOf(json).assertHas("$.events[0].payload.curve.startAtMs", ScenarioErrorCode.PAST_TIME)
    }

    @Test
    fun `REQUIRED 기능에 assertion이 없으면 거절한다`() {
        val json = ScenarioFixtures.valid().with("capabilities.report", JsonPrimitive("REQUIRED"))

        errorsOf(json).assertHas("$.expected.assertions", ScenarioErrorCode.MISSING_ASSERTION)
    }

    @Test
    fun `initialData의 profile·stage는 모양을 검사하고 내용은 소유 decoder에 맡긴다`() {
        errorsOf(ScenarioFixtures.valid().with("initialData.stage", null).withHash())
            .assertHas("$.initialData.stage", ScenarioErrorCode.MISSING_FIELD)
        errorsOf(ScenarioFixtures.valid().with("initialData.profile", JsonArray(emptyList())).withHash())
            .assertHas("$.initialData.profile", ScenarioErrorCode.INVALID_VALUE)

        val extraKey = obj("foundation" to obj(), "ladders" to JsonArray(emptyList()), "reservations" to JsonArray(emptyList()))
        errorsOf(ScenarioFixtures.valid().with("initialData.stage", extraKey).withHash())
            .assertHas("$.initialData.stage.reservations", ScenarioErrorCode.UNKNOWN_FIELD)

        val ladderNotObject = obj("foundation" to obj("stage" to JsonPrimitive("any")), "ladders" to JsonArray(listOf(JsonPrimitive(1))))
        errorsOf(ScenarioFixtures.valid().with("initialData.stage", ladderNotObject).withHash())
            .assertHas("$.initialData.stage.ladders[0]", ScenarioErrorCode.INVALID_VALUE)

        val stage =
            obj(
                "foundation" to obj("stage" to JsonPrimitive("checked-later")),
                "ladders" to JsonArray(listOf(obj("id" to JsonPrimitive("x")))),
            )
        assertTrue(parse(ScenarioFixtures.valid().with("initialData.stage", stage).withHash()) is ScenarioParseResult.Valid)
    }

    // initialData를 바꾸면 baseline 해시도 다시 맞춘다.
    private fun JsonObject.withHash(): JsonObject =
        with("baseline.initialDataHash", JsonPrimitive(CanonicalJson.sha256(getValue("initialData"))))

    @Test
    fun `JSON 문법이 틀리면 INVALID_JSON으로 거절한다`() {
        val errors = (ScenarioParser.parse("{\"schemaVersion\": \"1.0.0\",}") as ScenarioParseResult.Invalid).errors

        assertEquals(ScenarioErrorCode.INVALID_JSON, errors.single().code)
    }
}
