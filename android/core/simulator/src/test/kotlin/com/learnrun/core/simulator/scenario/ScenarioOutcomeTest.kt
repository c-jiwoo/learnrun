package com.learnrun.core.simulator.scenario

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.simulator.control.RunnerControl
import com.learnrun.core.simulator.input.InputGenerator
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

// T128: 결과별 시나리오 10종(FR-039)의 outcome 비율. 파일 값은 비율을 시나리오 자신의 목표·범위에 적용한 값이고,
// 다른 목표·범위에 적용하면 종료 시각·종료 명령·러너 페이스가 비율대로 바뀐다.
class ScenarioOutcomeTest {
    private fun load(name: String): Scenario {
        val parsed = ScenarioResources.load(name)
        assertTrue(parsed is ScenarioParseResult.Valid, "$name: $parsed")
        return (parsed as ScenarioParseResult.Valid).scenario
    }

    private fun start(scenario: Scenario): JsonObject =
        scenario.initialData
            .getValue("startCondition")
            .jsonObject
            .getValue("start")
            .jsonObject

    // 시나리오 시작 조건의 이번 러닝 목표와 목표 페이스 범위.
    private fun ownGoal(scenario: Scenario): Goal =
        Goal(
            Axis.DURATION,
            durationMs =
                start(scenario)
                    .getValue("goalSnapshot")
                    .jsonObject
                    .getValue("goal")
                    .jsonObject
                    .getValue("durationMs")
                    .jsonPrimitive.long,
        )

    private fun ownRange(scenario: Scenario): PaceRange {
        val pace = start(scenario).getValue("targetPace").jsonObject
        return PaceRange(pace.getValue("fastSecPerKm").jsonPrimitive.double, pace.getValue("slowSecPerKm").jsonPrimitive.double)
    }

    private fun finishAt(scenario: Scenario): Long = scenario.events.single { it.payload == EventPayload.RunCommand(RunAction.FINISH) }.atMs

    @Test
    fun `결과별 시나리오는 10종이고 앱 목록에 보이며 기본 6종 집계에는 들어가지 않는다`() {
        assertEquals(10, ScenarioResources.OUTCOMES.size)
        assertTrue(ScenarioResources.available().containsAll(ScenarioResources.OUTCOMES))
        assertTrue(ScenarioResources.OUTCOMES.none { it in ScenarioResources.NAMES })
    }

    @ParameterizedTest
    @MethodSource("outcomes")
    fun `10분 목표이고 비율을 자기 목표·범위에 적용하면 파일 값 그대로다`(name: String) {
        val scenario = load(name)
        val outcome = scenario.outcome!!
        // 후반 피로만 11분 목표다. 008 초반 기준(3~8분) 뒤 2분 이어진 저하로 신호가 열린 다음에 목표 자동 종료(006 FR-025)가 오게 한다.
        val goalMs = if (name == "result-late-fatigue") 660_000L else 600_000L
        assertEquals(goalMs, ownGoal(scenario).durationMs)

        val applied = OutcomeScaling.apply(scenario, ownGoal(scenario), ownRange(scenario))!!.scenario

        assertEquals(scenario.endAtMs, applied.endAtMs)
        assertEquals(scenario.events, applied.events)
        assertEquals(scenario.runner, applied.runner)
        assertEquals(scenario.course, applied.course)
        assertEquals(scenario.expected, applied.expected)
        assertEquals(scenario.endAtMs, finishAt(scenario))
        outcome.lengthRatio?.let { assertEquals(Math.round(goalMs * it), scenario.endAtMs) }
    }

    @Test
    fun `통과 계열은 12분, 실패는 8분, 짧은 기록은 2분 30초다`() {
        assertEquals(720_000L, load("result-pass").endAtMs)
        assertEquals(720_000L, load("result-overpace").endAtMs)
        assertEquals(720_000L, load("result-challenge-pass").endAtMs)
        assertEquals(480_000L, load("result-fail").endAtMs)
        assertEquals(480_000L, load("result-challenge-fail").endAtMs)
        assertEquals(150_000L, load("result-short").endAtMs)
        // 후반 피로는 11분 목표의 1.2배(13분 12초)다.
        assertEquals(792_000L, load("result-late-fatigue").endAtMs)
        // 구간 페이스 변동계수는 1km 구간 2개 이상이 있어야 계산한다. 목표(10분)에서 자동 종료하므로 그 전에 2km를 넘게 빠르게 달리고,
        // 종료 명령은 15분(1.5배)에 둔다.
        assertEquals(900_000L, load("result-pass-swing").endAtMs)
        // 더 높은 단계 안내는 늘리기 여정 계정에 맞출 때 여러 단계 위 거리에 닿도록 1.5배 길이와 빠른 페이스를 둔다.
        assertEquals(900_000L, load("result-level-up").endAtMs)
    }

    @Test
    fun `기존 시나리오에는 outcome이 없다`() {
        (ScenarioResources.NAMES + ScenarioResources.EXTRA).forEach { assertNull(load(it).outcome, it) }
    }

    // 계정 목표 30분, 범위 6:00~6:30/km(가운데 6:15)에 적용한다.
    private val goal30 = Goal(Axis.DURATION, durationMs = 1_800_000)
    private val range = PaceRange(360.0, 390.0)

    @Test
    fun `목표 30분이면 길이를 비율대로 늘리고 종료 명령을 옮긴다`() {
        val pass = OutcomeScaling.apply(load("result-pass"), goal30, range)!!
        assertEquals(2_160_000L, pass.scenario.endAtMs)
        assertEquals(2_160_000L, finishAt(pass.scenario))
        assertEquals(375.0, pass.basePaceSecPerKm)
        assertEquals(375.0, pass.scenario.runner.basePaceSecPerKm)
        // 끝 시각에 보던 기대 결과도 새 끝 시각으로 옮긴다.
        assertTrue(
            pass.scenario.expected.assertions
                .all { it.atMs == 2_160_000L },
        )

        val fail = OutcomeScaling.apply(load("result-fail"), goal30, range)!!
        assertEquals(1_440_000L, fail.scenario.endAtMs)
        assertEquals(1_440_000L, finishAt(fail.scenario))
    }

    @Test
    fun `페이스는 범위 기준점에서 비율만큼 벗어난다`() {
        // 빠른 쪽 경계 360 × 0.9, 느린 쪽 경계 390 × 1.1.
        assertEquals(324.0, OutcomeScaling.apply(load("result-overpace"), goal30, range)!!.basePaceSecPerKm)
        assertEquals(429.0, OutcomeScaling.apply(load("result-too-slow"), goal30, range)!!.basePaceSecPerKm)

        val fatigue = OutcomeScaling.apply(load("result-late-fatigue"), goal30, range)!!
        // 빠른 쪽 경계 × 0.93로 달리다 종료 시각의 20/33(11분 목표에서 8:00)부터 느린 쪽 경계까지 느려진다.
        // 2,160초 × 20/33 = 1,309.09초를 입력 간격 1초로 내린다.
        assertEquals(334.8, fatigue.basePaceSecPerKm)
        assertEquals(1_309_000L, fatigue.fatigueStartAtMs)
        assertEquals(1_309_000L, fatigue.scenario.runner.fatigueCurve.startAtMs)
        assertEquals(390.0, fatigue.scenario.runner.fatigueCurve.endPaceSecPerKm)
        assertTrue(fatigue.scenario.runner.fatigueCurve.enabled)
    }

    @Test
    fun `흔들림은 1km마다 평소 페이스와 빠른 페이스를 번갈아 바꾼다`() {
        val swing = OutcomeScaling.apply(load("result-pass-swing"), goal30, range)!!
        // 평소 360 × 0.7 = 252초/km, 흔들림 360 × 0.55 = 198초/km. 경계는 252초, 450초, 702초 …
        // 목표에서 자동 종료(006 FR-025)하므로 목표 전에 1km 구간 2개가 생기게 빠르게 둔다.
        assertEquals(252.0, swing.basePaceSecPerKm)
        assertEquals(198.0, swing.swingPaceSecPerKm)
        val events = swing.scenario.events.filter { it.eventId.startsWith(OutcomeScaling.SWING_EVENT_PREFIX) }
        assertEquals(listOf(252_000L, 450_000L, 702_000L), events.take(3).map { it.atMs })
        assertEquals(
            listOf(198.0, null, 198.0),
            events.take(3).map { (it.payload as EventPayload.RunnerOverride).value },
        )
        assertTrue(events.all { it.atMs < swing.scenario.endAtMs })
        assertEquals(2_700_000L, swing.scenario.endAtMs)
    }

    @Test
    fun `길이가 절대값인 짧은 기록은 목표가 달라도 그대로다`() {
        val short = OutcomeScaling.apply(load("result-short"), goal30, range)!!
        assertEquals(150_000L, short.scenario.endAtMs)
        assertEquals(375.0, short.basePaceSecPerKm)
    }

    @Test
    fun `시간 목표에 거리도 있으면 가운데 페이스를 목표 거리 페이스보다 2% 빠르게 둔다`() {
        // 늘리기 여정 2단계 도전: 30분 안 3,720m, 범위 7:48.9~8:18.9/km. 가운데 483.9초/km가 곧 목표 거리 페이스(1800/3.72)라
        // 그대로 달리면 몇 m 모자라 실패한다(Jira S15P31E104-506). 483.9 × 0.98 = 474.2초/km.
        val extend = Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 3_720.0)
        val extendRange = PaceRange(468.9, 498.9)
        listOf("result-pass", "result-challenge-pass").forEach {
            assertEquals(474.2, OutcomeScaling.apply(load(it), extend, extendRange)!!.basePaceSecPerKm, it)
        }
        // 흔들림은 빠른 쪽 기준점이라 보정하지 않는다. 468.9 × 0.7 = 328.2초/km.
        assertEquals(328.2, OutcomeScaling.apply(load("result-pass-swing"), extend, extendRange)!!.basePaceSecPerKm)
        // 길이는 그대로 목표 시간 × 비율이다.
        assertEquals(2_160_000L, OutcomeScaling.apply(load("result-pass"), extend, extendRange)!!.scenario.endAtMs)
        // 빠른 쪽·느린 쪽 기준점은 바꾸지 않는다.
        assertEquals(548.8, OutcomeScaling.apply(load("result-too-slow"), extend, extendRange)!!.basePaceSecPerKm, 0.1)
        assertEquals(422.0, OutcomeScaling.apply(load("result-overpace"), extend, extendRange)!!.basePaceSecPerKm, 0.1)
        // 2% 빠르게 하면 범위를 벗어나면 빠른 쪽 경계에서 멈춘다.
        val tight = PaceRange(480.0, 490.0)
        assertEquals(480.0, OutcomeScaling.apply(load("result-pass"), extend, tight)!!.basePaceSecPerKm)
        // offsetRatio는 보정한 기준점에 곱한다. MIDDLE에 +5%면 474.2보다 5% 느리다.
        val slower = load("result-pass").let { it.copy(outcome = it.outcome!!.copy(pace = OutcomePace(PaceAnchor.MIDDLE, 0.05))) }
        assertEquals(497.9, OutcomeScaling.apply(slower, extend, extendRange)!!.basePaceSecPerKm)
        // 거리가 없는 시간 목표는 가운데 그대로다.
        assertEquals(375.0, OutcomeScaling.apply(load("result-pass"), goal30, range)!!.basePaceSecPerKm)
    }

    @Test
    fun `거리 목표면 목표 거리 × 비율을 정한 페이스로 달리는 시간이다`() {
        val distance = Goal(Axis.DISTANCE, distanceMeters = 5_000.0)
        // 6km × 375초/km = 2,250초.
        assertEquals(2_250_000L, OutcomeScaling.apply(load("result-pass"), distance, range)!!.scenario.endAtMs)
        // 흔들림: 7.5km = 252 + 198 + 252 + 198 + 252 + 198 + 252 + 0.5 × 198.
        assertEquals(1_701_000L, OutcomeScaling.apply(load("result-pass-swing"), distance, range)!!.scenario.endAtMs)
        assertNull(OutcomeScaling.apply(load("result-pass"), Goal(Axis.WEIGHT), range))
    }

    @Test
    fun `다시 정한 시나리오도 입력을 만들 수 있다`() {
        val applied = OutcomeScaling.apply(load("result-pass-swing"), goal30, range)!!.scenario
        val ticks = InputGenerator(applied, watchEnabled = false).generateAll()
        assertTrue(ticks.isNotEmpty())
    }

    private fun source(name: String): JsonObject = Json.parseToJsonElement(ScenarioResources.text(name)).jsonObject

    @Test
    fun `outcome 필드를 쓰고 다시 읽는다`() {
        val scenario = load("result-late-fatigue")
        val json = JsonObject(source("result-late-fatigue") + ("outcome" to ScenarioExporter.outcomeJson(scenario.outcome!!)))
        val parsed = ScenarioParser.parse(json.toString()) as ScenarioParseResult.Valid
        assertEquals(scenario.outcome, parsed.scenario.outcome)
    }

    @Test
    fun `내보내기는 비율로 다시 정한 종료 시각과 이벤트를 쓴다`() {
        val applied = OutcomeScaling.apply(load("result-pass"), goal30, range)!!.scenario
        val control = RunnerControl(applied, InputGenerator(applied, watchEnabled = false))

        val exported =
            ScenarioExporter.export(source("result-pass"), control.applied, false, applied.runner, applied.course, timing = applied)
                as ScenarioExporter.Result.Exported

        assertEquals(2_160_000L, exported.scenario.endAtMs)
        assertEquals(2_160_000L, finishAt(exported.scenario))
        assertEquals(375.0, exported.scenario.runner.basePaceSecPerKm)
        assertTrue(
            exported.scenario.expected.assertions
                .all { it.atMs == 2_160_000L },
        )
        // 비율은 그대로 남아 다시 읽은 시나리오도 계정 목표에 맞출 수 있다.
        // 계정 목표에 맞춘 값이 파일에 그대로 적혔으므로 outcome은 빼서 다시 맞추지 않는다.
        assertNull(exported.scenario.outcome)
        assertTrue("outcome" !in exported.json)
        assertEquals(applied.course.repeatCount, exported.scenario.course.repeatCount)
    }

    @Test
    fun `비율로 맞춰 내보낸 파일을 다시 읽어 재생하면 같은 입력이 나온다`() {
        val applied = OutcomeScaling.apply(load("result-pass-swing"), goal30, range)!!.scenario
        val control = RunnerControl(applied, InputGenerator(applied, watchEnabled = false))
        val exported =
            ScenarioExporter.export(source("result-pass-swing"), control.applied, false, applied.runner, applied.course, timing = applied)
                as ScenarioExporter.Result.Exported

        val replay = ScenarioParser.parse(CanonicalJson.write(exported.json)) as ScenarioParseResult.Valid

        val digest = { s: Scenario ->
            InputGenerator.digest(
                InputGenerator(s, watchEnabled = false).generateAll().flatMap { it.envelopes },
            )
        }
        assertEquals(digest(applied), digest(replay.scenario))
        assertEquals(
            exported.json
                .getValue("expected")
                .jsonObject
                .getValue("inputDigest")
                .jsonPrimitive.content,
            digest(replay.scenario),
        )
        assertEquals(applied.endAtMs, replay.scenario.endAtMs)
        assertEquals(applied.events, replay.scenario.events)
    }

    @Test
    fun `코스는 종료 시각까지 달릴 거리에 여유를 더한 바퀴 수로 바꾼다`() {
        listOf("result-pass", "result-pass-swing", "result-overpace", "result-late-fatigue", "result-level-up").forEach { name ->
            val applied = OutcomeScaling.apply(load(name), goal30, range)!!.scenario
            val meters = OutcomeScaling.distanceMeters(applied.runner, applied.events, applied.endAtMs, applied.inputIntervalMs)
            val total = applied.course.totalDistanceMeters * applied.course.repeatCount
            assertTrue(total >= meters * (1 + OutcomeScaling.COURSE_MARGIN_RATIO), "$name: 코스 ${total}m < 필요 ${meters}m")
            // 바퀴를 하나 덜 돌면 여유가 모자라다(필요 이상으로 늘리지 않는다).
            assertTrue(total - applied.course.totalDistanceMeters < meters * (1 + OutcomeScaling.COURSE_MARGIN_RATIO), name)
        }
        // 36분 × 6:15/km = 5.76km. 400m 트랙 15.84바퀴 → 16바퀴.
        val pass = OutcomeScaling.apply(load("result-pass"), goal30, range)!!.scenario
        assertEquals("track-400m", pass.course.courseId)
        assertEquals(5_760.0, OutcomeScaling.distanceMeters(pass.runner, pass.events, pass.endAtMs, pass.inputIntervalMs), 1.0)
        assertEquals(16, pass.course.repeatCount)
    }

    @Test
    fun `반복할 수 없는 코스가 짧거나 종료 시각이 입력 간격보다 짧으면 거절한다`() {
        // 4.4km 직선(폐경로가 아님)에 결과 비율을 붙이면 36분 5.76km를 덮지 못한다.
        val straight = load("result-pass").copy(course = load("normal-run").course)
        val rejected = OutcomeScaling.scale(straight, goal30, range)
        assertTrue(rejected is OutcomeScaling.Result.Rejected, "$rejected")
        assertTrue((rejected as OutcomeScaling.Result.Rejected).reason.contains("반복할 수 없다"))
        assertNull(OutcomeScaling.apply(straight, goal30, range))
        // 짧은 목표면 같은 직선도 덮는다.
        assertNotNull(OutcomeScaling.apply(straight, Goal(Axis.DURATION, durationMs = 600_000), range))

        val tiny = OutcomeScaling.scale(load("result-pass"), Goal(Axis.DURATION, durationMs = 400), range)
        assertTrue(tiny is OutcomeScaling.Result.Rejected && tiny.reason.contains("입력 간격"), "$tiny")
    }

    @Test
    fun `outcome 값이 틀리면 경로로 거절한다`() {
        val base = source("result-pass")
        val outcome = base.getValue("outcome").jsonObject

        fun errors(changed: JsonObject): List<ScenarioError> {
            val result = ScenarioParser.parse(JsonObject(base + ("outcome" to changed)).toString())
            assertTrue(result is ScenarioParseResult.Invalid, "거절돼야 한다: $result")
            return (result as ScenarioParseResult.Invalid).errors
        }

        val pace = outcome.getValue("pace").jsonObject
        assertTrue(
            errors(JsonObject(outcome + ("pace" to JsonObject(pace + ("offsetRatio" to JsonPrimitive(-1.0))))))
                .any { it.path == "$.outcome.pace.offsetRatio" && it.code == ScenarioErrorCode.OUT_OF_RANGE },
        )
        assertTrue(
            errors(JsonObject(outcome + ("pace" to JsonObject(pace + ("anchor" to JsonPrimitive("EDGE"))))))
                .any { it.path == "$.outcome.pace.anchor" && it.code == ScenarioErrorCode.INVALID_VALUE },
        )
        assertTrue(
            errors(JsonObject(outcome + ("lengthRatio" to JsonPrimitive(0))))
                .any { it.path == "$.outcome.lengthRatio" && it.code == ScenarioErrorCode.OUT_OF_RANGE },
        )
        assertTrue(errors(JsonObject(outcome - "swing")).any { it.path == "$.outcome.swing" && it.code == ScenarioErrorCode.MISSING_FIELD })
        assertTrue(
            errors(JsonObject(outcome + ("extra" to JsonNull))).any {
                it.path == "$.outcome.extra" &&
                    it.code == ScenarioErrorCode.UNKNOWN_FIELD
            },
        )
        val fatigue = source("result-late-fatigue").getValue("outcome").jsonObject
        val fatigueBase = source("result-late-fatigue")
        val wrongStart =
            JsonObject(
                fatigue + ("fatigue" to JsonObject(fatigue.getValue("fatigue").jsonObject + ("startRatio" to JsonPrimitive(1.0)))),
            )
        val result = ScenarioParser.parse(JsonObject(fatigueBase + ("outcome" to wrongStart)).toString())
        assertTrue(
            (result as ScenarioParseResult.Invalid).errors.any { it.path == "$.outcome.fatigue.startRatio" },
        )
    }

    companion object {
        @JvmStatic
        fun outcomes() = ScenarioResources.OUTCOMES
    }
}
