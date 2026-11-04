package com.learnrun.core.domain.report.judge

import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.ImprovementKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.domain.report.ReportResult
import com.learnrun.core.domain.report.ReportRules
import com.learnrun.core.fixtures.report.ReportGoldenSamples
import com.learnrun.core.fixtures.report.ReportGoldenSamples.RUN_START
import com.learnrun.core.fixtures.report.ReportStarts
import com.learnrun.core.fixtures.report.ReportTracks
import com.learnrun.core.fixtures.report.ReportTracks.Leg
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.util.Random
import kotlin.math.max
import kotlin.math.sqrt

/**
 * T108: 판정 창 규칙(FR-001·FR-003)을 GPS 잡음이 섞인 가상 러닝 7개로 반복 판정한다.
 *
 * 7:30 목표(범위 7:15~7:45)로 30분 달린 러닝이다. 1초마다 속도에 AR(1) 잡음(φ 0.95, 세기 0.15m/s, 1분 창 페이스 약 ±26초/km)을
 * 더해 경로를 만들고, 실제 [ReportJudgementEngine]이 경로 → 1분 창 → 비율·깊이 가드로 판정한다. 같은 러닝을 잡음 시드만 바꿔
 * [RUNS]번 돌려 통과 비율을 본다. 잡음 세기는 실측 전 가정이라 기준은 넉넉하게 두고, 결과 표는 build/reports에 남긴다.
 */
class PaceJudgementSimulationTest {
    private val pace730 = PaceRange(fastSecPerKm = 435.0, slowSecPerKm = 465.0)
    private val engine = ReportJudgementEngine(ReportGoldenSamples.clock())
    private val oneMinuteEngine =
        ReportJudgementEngine(ReportGoldenSamples.clock(), ReportRules(judgementWindow = JudgementWindowRules.RAW))

    // NONE은 기준을 걸지 않고 결과만 남기는 비교 표본이다.
    private enum class Expect { PASS, FAIL, NONE }

    /**
     * [paceAt]은 분 → 초/km. [biasAt]은 분 → 속도 편향(m/s), GPS가 실제보다 느리게 밀린 구간이다.
     * [flagged]면 그 구간을 006처럼 `SIGNAL_LOST`로 남긴다(정확도 불량이 10초 넘게 이어지면 LocationFilter가 연다).
     */
    private class Case(
        val id: String,
        val name: String,
        val expect: Expect,
        val paceAt: (Double) -> Double,
        val biasAt: (Int) -> Double = { 0.0 },
        val flagged: Boolean = false,
        // 범위 안(7:15~7:45)을 달린 러닝. "빨랐어요" 고칠 점이 나오면 안 된다.
        val inRange: Boolean = false,
    )

    private val cases =
        listOf(
            Case("A", "고르게 7:27", Expect.PASS, { 447.0 }, inRange = true),
            Case("B", "빠르게 6:40", Expect.PASS, { 400.0 }),
            Case("C", "완만한 처짐 7:18→7:46", Expect.PASS, { m -> 438.0 + 28.0 * m / 30 }, inRange = true),
            Case("D", "후반 꺾임 20분 뒤 8:40까지", Expect.FAIL, { m -> if (m < 20) 445.0 else 445.0 + (m - 20) * 7.5 }),
            Case("E", "GPS 불량 7:27, 8분 신호 불량 표시", Expect.PASS, { 447.0 }, ::gpsBias, flagged = true, inRange = true),
            Case("F", "과속 후 무너짐", Expect.FAIL, { m ->
                if (m < 6) {
                    380.0
                } else if (m < 14) {
                    380.0 + (m - 6) * 13.75
                } else {
                    490.0
                }
            }),
            Case("G", "처음부터 느림 7:55", Expect.FAIL, { 475.0 }),
            // 정확도 표시 없이 GPS만 느리게 밀린 경우. 판정이 거를 방법이 없어 기준 없이 결과만 본다.
            Case("E′", "GPS 밀림 7:27, 표시 없음(비교)", Expect.NONE, { 447.0 }, ::gpsBias),
        )

    private fun gpsBias(minute: Int): Double = if (minute in BIAS_MINUTES_1 || minute in BIAS_MINUTES_2) GPS_BIAS else 0.0

    private fun route(
        case: Case,
        seed: Long,
        noise: Double,
    ) = run {
        val random = Random(seed)
        val k = noise * sqrt(1 - PHI * PHI)
        var e = 0.0
        val legs =
            List(MINUTES * 60) { second ->
                e = PHI * e + k * random.nextGaussian()
                val speed = 1_000.0 / case.paceAt((second + 0.5) / 60.0) + e + case.biasAt(second / 60)
                Leg(1, 1_000.0 / max(MIN_SPEED, speed))
            }
        val segments =
            if (case.flagged) {
                listOf(BIAS_MINUTES_1, BIAS_MINUTES_2).mapIndexed { i, minutes ->
                    ReportTracks.segment(i, RUN_START, TrackSegmentKind.SIGNAL_LOST, minutes.first * 60L, (minutes.last + 1) * 60L)
                }
            } else {
                emptyList()
            }
        ReportTracks.tracking(ReportTracks.route(RUN_START, legs), segments = segments).copy(completed = true)
    }

    private fun passed(
        engine: ReportJudgementEngine,
        case: Case,
        seed: Long,
        noise: Double,
    ): Boolean = judge(engine, case, seed, noise).passed == true

    private fun judge(
        engine: ReportJudgementEngine,
        case: Case,
        seed: Long,
        noise: Double,
    ): ReportResult {
        val start = ReportStarts.start(RunKind.MAINTENANCE, targetPace = pace730)
        return engine.evaluate(
            start,
            TrackingResult(route(case, seed, noise)),
            fatigue = null,
            elevation = null,
            kind = RunKind.MAINTENANCE,
        )
    }

    // "빨랐어요" 고칠 점이 나온 비율. 판정과 따로 고칠 점이 잡음에 끌려가는지 본다.
    private fun fastHintRate(case: Case): Double =
        (1..RUNS).count { judge(engine, case, it * 7L + 1, NOISE).improvement.kind == ImprovementKind.FAST }.toDouble() / RUNS

    private fun passRate(
        engine: ReportJudgementEngine,
        case: Case,
    ): Double = (1..RUNS).count { passed(engine, case, it * 7L + 1, NOISE) }.toDouble() / RUNS

    @Test
    fun `가상 러닝 7개를 잡음만 바꿔 반복 판정하면 기대한 쪽으로 갈린다`() {
        val rows =
            cases.map { case ->
                Row(
                    case = case,
                    clean = passed(engine, case, 1, 0.0),
                    rate = passRate(engine, case),
                    oneMinuteRate = passRate(oneMinuteEngine, case),
                    fastHintRate = fastHintRate(case),
                )
            }
        report(rows)

        rows.forEach { row ->
            if (row.case.expect == Expect.NONE) return@forEach
            val expectedClean = row.case.expect == Expect.PASS
            assertTrue(row.clean == expectedClean, "${row.case.id} 잡음 없이 ${if (expectedClean) "통과" else "실패"}해야 한다")
            if (row.case.inRange) {
                assertTrue(row.fastHintRate <= MAX_FAST_HINT_RATE, "${row.case.id} 빠름 고칠 점 비율 ${row.fastHintRate}")
            }
            when (row.case.expect) {
                Expect.PASS -> assertTrue(row.rate >= MIN_PASS_RATE, "${row.case.id} 통과 비율 ${row.rate} < $MIN_PASS_RATE")
                Expect.FAIL -> assertTrue(row.rate <= MAX_FAIL_PASS_RATE, "${row.case.id} 통과 비율 ${row.rate} > $MAX_FAIL_PASS_RATE")
                Expect.NONE -> Unit
            }
        }
    }

    private class Row(
        val case: Case,
        val clean: Boolean,
        val rate: Double,
        val oneMinuteRate: Double,
        val fastHintRate: Double,
    )

    private fun report(rows: List<Row>) {
        val pct = { x: Double -> "${Math.round(x * 100)}%" }
        val table =
            buildString {
                appendLine("| 러닝 | 기대 | 잡음 없을 때 | 판정 규칙 통과 비율 | 1분 창 그대로(비교) | 빠름 고칠 점 |")
                appendLine("| --- | --- | --- | --- | --- | --- |")
                rows.forEach { row ->
                    val expect =
                        when (row.case.expect) {
                            Expect.PASS -> "통과"
                            Expect.FAIL -> "실패"
                            Expect.NONE -> "-"
                        }
                    val clean = if (row.clean) "통과" else "실패"
                    appendLine(
                        "| ${row.case.id} ${row.case.name} | $expect | $clean | ${pct(
                            row.rate,
                        )} | ${pct(row.oneMinuteRate)} | ${pct(row.fastHintRate)} |",
                    )
                }
            }
        File("build/reports").mkdirs()
        File("build/reports/pace-judgement-simulation.md").writeText(table)
        println(table)
    }

    private companion object {
        const val MINUTES = 30
        const val RUNS = 200
        const val PHI = 0.95
        const val NOISE = 0.15
        const val MIN_SPEED = 0.6
        const val GPS_BIAS = -0.35
        val BIAS_MINUTES_1 = 8..11
        val BIAS_MINUTES_2 = 18..21

        // 잡음 세기가 실측 전 가정이라 기준은 넉넉하게 둔다.
        const val MIN_PASS_RATE = 0.85
        const val MAX_FAIL_PASS_RATE = 0.25
        const val MAX_FAST_HINT_RATE = 0.10
    }
}
