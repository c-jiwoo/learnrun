package com.learnrun.core.domain.fatigue

import com.learnrun.core.domain.fatigue.input.RecordFrameSource
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.model.run.IntervalKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.fixtures.fatigue.FatigueScenario
import com.learnrun.core.fixtures.fatigue.FatigueScenarios
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Duration
import java.time.Instant
import java.util.UUID

/** SC-001 평가 틀(파서·엔진 재생·지표·표)을 합성 자료로 검증한다. 여기 자료는 정확도 근거가 아니다. */
class LabeledFatigueEvaluationTest {
    private val labeledAt = Instant.parse("2026-10-29T00:00:00Z")

    private fun encode(
        scenario: FatigueScenario,
        expected: Boolean,
    ): String =
        LabeledFatigueEvaluation.encode(
            runId = scenario.run.id.toString(),
            fatigueExpected = expected,
            labeledBy = "tester",
            labeledAt = labeledAt,
            context = scenario.context(),
            segments = FatigueEngine.segmentsOf(scenario.run),
            frames = RecordFrameSource.frames(scenario.run),
        )

    private fun firstFatigueOfReplay(scenario: FatigueScenario): Instant? =
        FatigueEngine
            .replay(scenario.run, scenario.context())
            .signals
            .filter { it.kind == FatigueSignalKind.FATIGUE }
            .minOfOrNull { it.startedAt }

    private fun minimalJson(
        runId: String = UUID.randomUUID().toString(),
        labeledBy: String = "tester",
        runKind: String = "MAINTENANCE",
        segments: String = "[]",
        frameTimes: List<String> = listOf("2026-10-01T00:00:05Z", "2026-10-01T00:00:10Z"),
        context: String = "",
    ): String {
        val frames =
            frameTimes.mapIndexed { i, at ->
                """{"at":"$at","movingMs":${(i + 1) * 5000},"distanceMeters":${(i + 1) * 15.0},"state":"RUNNING",
                "routeDeltaMeters":15.0,"gapDistanceMeters":null,"cadence":[{"at":"$at","spm":170.5}],
                "heartRate":[{"at":"$at","bpm":150,"trusted":false}],"dropped":false}"""
            }
        return """{"runId":"$runId","fatigueExpected":true,"labeledBy":"$labeledBy","labeledAt":"2026-10-02T00:00:00Z",
            "context":{"runKind":"$runKind","mode":"PHONE","startedAt":"2026-10-01T00:00:00Z"$context},
            "segments":$segments,"frames":[${frames.joinToString(",")}]}"""
    }

    private fun result(
        expected: Boolean,
        detected: Boolean,
    ): LabeledFatigueResult {
        val record = LabeledFatigueEvaluation.parse("x.json", minimalJson()).copy(fatigueExpected = expected)
        return LabeledFatigueResult(record, detected, null, emptyList(), if (detected) 1 else 0, 0, 0)
    }

    private fun results(
        positives: Int,
        truePositives: Int,
        negatives: Int,
        falsePositives: Int,
    ): List<LabeledFatigueResult> =
        List(positives) { result(expected = true, detected = it < truePositives) } +
            List(negatives) { result(expected = false, detected = it < falsePositives) }

    @Test
    fun `케이던스 하락 기록을 JSON으로 왕복하면 엔진 재생과 같은 첫 피로 신호를 낸다`() {
        val scenario = FatigueScenarios.cadenceDrop15Min()

        val record = LabeledFatigueEvaluation.parse("drop.json", encode(scenario, expected = true))
        val result = LabeledFatigueEvaluation.evaluate(record)

        assertEquals(scenario.run.id, record.context.runId)
        assertEquals(RecordFrameSource.frames(scenario.run), record.frames)
        assertTrue(result.detected)
        assertEquals(LabeledOutcome.TP, result.outcome)
        assertEquals(firstFatigueOfReplay(scenario), result.firstFatigueAt)
        assertEquals(Duration.ofMinutes(15), result.firstFatigueElapsed)
    }

    @Test
    fun `일정한 기록은 신호가 없고 피로 없음 라벨이면 TN이다`() {
        val result =
            LabeledFatigueEvaluation.evaluate(
                LabeledFatigueEvaluation.parse("steady.json", encode(FatigueScenarios.steady(), false)),
            )

        assertFalse(result.detected)
        assertNull(result.firstFatigueAt)
        assertEquals(LabeledOutcome.TN, result.outcome)
    }

    @Test
    fun `인터벌 기록은 segments를 넣어 엔진 재생과 같은 결과를 낸다`() {
        val scenario = FatigueScenarios.longInterval(slowLastRecovery = true)

        val record = LabeledFatigueEvaluation.parse("interval.json", encode(scenario, expected = true))
        val result = LabeledFatigueEvaluation.evaluate(record)

        assertEquals(FatigueEngine.segmentsOf(scenario.run), record.segments)
        assertEquals(firstFatigueOfReplay(scenario), result.firstFatigueAt)
        assertEquals(firstFatigueOfReplay(scenario) != null, result.detected)
    }

    @Test
    fun `선택 맥락 필드는 키가 없거나 null이면 null이고 있으면 읽는다`() {
        val missing = LabeledFatigueEvaluation.parse("a.json", minimalJson())
        assertNull(missing.context.experience)
        assertNull(missing.context.checkIn)
        assertNull(missing.context.birthYear)
        assertEquals(RunMode.PHONE, missing.context.mode)
        assertNull(missing.frames.first().gapDistanceMeters)
        assertFalse(
            missing.frames
                .first()
                .heartRate
                .single()
                .trusted,
        )

        val filled =
            LabeledFatigueEvaluation.parse(
                "b.json",
                minimalJson(
                    context =
                        ""","experience":null,"birthYear":1995,"checkIn":{"pain":false,"fatigue":4},""" +
                            """"previousPerceivedExertion":3,"previousStagePassed":true""",
                ),
            )
        assertEquals(1995, filled.context.birthYear)
        assertEquals(CheckInSummary(pain = false, fatigue = 4), filled.context.checkIn)
        assertEquals(3, filled.context.previousPerceivedExertion)
        assertEquals(true, filled.context.previousStagePassed)
    }

    @Test
    fun `인터벌 segments의 마지막 종료 kind null을 읽는다`() {
        val record =
            LabeledFatigueEvaluation.parse(
                "i.json",
                minimalJson(
                    runKind = "INTERVAL",
                    segments = """[{"kind":"FAST","startedAt":"2026-10-01T00:00:00Z"},{"kind":null,"startedAt":"2026-10-01T00:00:10Z"}]""",
                ),
            )

        assertEquals(RunKind.INTERVAL, record.context.runKind)
        assertEquals(listOf(IntervalKind.FAST, null), record.segments.map { it.first })
    }

    @Test
    fun `형식이 틀리면 파일 이름과 이유를 담아 실패한다`() {
        val cases =
            mapOf(
                "no-run-id.json" to minimalJson().replace(""""runId":""", """"id":"""),
                "bad-uuid.json" to minimalJson(runId = "run-1"),
                "blank-labeler.json" to minimalJson(labeledBy = " "),
                "not-monotonic.json" to minimalJson(frameTimes = listOf("2026-10-01T00:00:10Z", "2026-10-01T00:00:05Z")),
                "no-frames.json" to minimalJson(frameTimes = emptyList()),
                "steady-with-segments.json" to minimalJson(segments = """[{"kind":"FAST","startedAt":"2026-10-01T00:00:00Z"}]"""),
                "label-string.json" to minimalJson().replace(""""fatigueExpected":true""", """"fatigueExpected":"true""""),
                "label-word.json" to minimalJson().replace(""""fatigueExpected":true""", """"fatigueExpected":"yes""""),
                "label-number.json" to minimalJson().replace(""""fatigueExpected":true""", """"fatigueExpected":1"""),
                "bpm-string.json" to minimalJson().replace(""""bpm":150""", """"bpm":"fast""""),
            )

        cases.forEach { (name, json) ->
            val error = assertThrows<IllegalArgumentException> { LabeledFatigueEvaluation.parse(name, json) }
            assertTrue(error.message!!.startsWith("$name:"), error.message)
        }
    }

    @Test
    fun `40개 20 대 20 구성이 아니면 이유를 돌려준다`() {
        val record = LabeledFatigueEvaluation.parse("x.json", minimalJson())

        fun records(
            positives: Int,
            negatives: Int,
        ) = List(positives) { record } + List(negatives) { record.copy(fatigueExpected = false) }

        assertNull(LabeledFatigueEvaluation.compositionProblem(records(20, 20)))
        assertEquals(
            "SC-001 미검증: 라벨 기록 39개(피로 있음 19·없음 20), 필요 40개(피로 있음 20·없음 20)",
            LabeledFatigueEvaluation.compositionProblem(records(19, 20)),
        )
        assertTrue(LabeledFatigueEvaluation.compositionProblem(records(21, 19))!!.contains("40개(피로 있음 21·없음 19)"))
    }

    @Test
    fun `같은 runId가 두 파일에 있으면 찾아낸다`() {
        val a = LabeledFatigueEvaluation.parse("a.json", minimalJson())
        val b = LabeledFatigueEvaluation.parse("b.json", minimalJson())
        val dup = a.copy(fileName = "c.json")

        assertEquals(mapOf(a.runId to listOf("a.json", "c.json")), LabeledFatigueEvaluation.duplicateRunIds(listOf(a, b, dup)))
    }

    @Test
    fun `재현율 80퍼센트와 거짓 신호율 10퍼센트는 경계값에서 통과한다`() {
        val pass = LabeledFatigueEvaluation.metrics(results(20, 16, 20, 2))
        assertEquals(0.8, pass.recall)
        assertEquals(0.1, pass.falsePositiveRate)
        assertTrue(pass.recallPasses)
        assertTrue(pass.falsePositiveRatePasses)

        val fail = LabeledFatigueEvaluation.metrics(results(20, 15, 20, 3))
        assertEquals(0.75, fail.recall)
        assertEquals(0.15, fail.falsePositiveRate)
        assertFalse(fail.recallPasses)
        assertFalse(fail.falsePositiveRatePasses)
    }

    @Test
    fun `라벨이 한쪽만 있으면 지표가 정의되지 않아 미달로 본다`() {
        val metrics = LabeledFatigueEvaluation.metrics(results(0, 0, 3, 0))

        assertTrue(metrics.recall.isNaN())
        assertFalse(metrics.recallPasses)
        assertTrue(metrics.falsePositiveRatePasses)
    }

    @Test
    fun `결과 표와 CSV에 기록별 판정과 지표가 나온다`() {
        val scenario = FatigueScenarios.cadenceDrop15Min()
        val detected = LabeledFatigueEvaluation.evaluate(LabeledFatigueEvaluation.parse("drop.json", encode(scenario, true)))
        val missed = result(expected = true, detected = false)
        val results = listOf(detected, missed)
        val metrics = LabeledFatigueEvaluation.metrics(results)

        val table = LabeledFatigueEvaluation.table(results, metrics).lines()
        assertTrue(table[0].startsWith("file"), table[0])
        assertTrue(table[2].contains("drop.json") && table[2].contains("TP") && table[2].contains("15:00"), table[2])
        assertTrue(table[3].contains("FN"), table[3])
        assertTrue(table.any { it.startsWith("recall 50.0% (1/2, 기준 ≥ 80.0%) FAIL") }, table.joinToString("\n"))

        val csv = LabeledFatigueEvaluation.csv(results, metrics).trimEnd().lines()
        assertEquals("file,runId,label,detected,outcome,firstFatigue,causes,fatigue,overload,drift,frames", csv[0])
        assertEquals(4 + 1, csv.size)
        assertEquals("recall,0.5", csv[3])
        assertEquals("falsePositiveRate,NaN", csv[4])
    }

    @Test
    fun `runId는 UUID 문자열 그대로 컨텍스트 id가 된다`() {
        val id = UUID.randomUUID()
        val record = LabeledFatigueEvaluation.parse("u.json", minimalJson(runId = id.toString()))

        assertEquals(Id(id), record.context.runId)
    }
}
