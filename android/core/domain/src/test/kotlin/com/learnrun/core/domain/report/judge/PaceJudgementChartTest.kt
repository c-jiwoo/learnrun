package com.learnrun.core.domain.report.judge

import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.fixtures.report.ReportGoldenSamples
import com.learnrun.core.fixtures.report.ReportGoldenSamples.RUN_START
import com.learnrun.core.fixtures.report.ReportStarts
import com.learnrun.core.fixtures.report.ReportTracks
import com.learnrun.core.fixtures.report.ReportTracks.Leg
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T109: 판정 그래프가 판정과 같은 창·이동 평균·깊이 가드를 쓰는지 본다. 7:30 목표(범위 7:15~7:45)로 30분 달린 기록이다.
class PaceJudgementChartTest {
    private val pace730 = PaceRange(fastSecPerKm = 435.0, slowSecPerKm = 465.0)
    private val start = ReportStarts.start(RunKind.MAINTENANCE, targetPace = pace730)
    private val engine = ReportJudgementEngine(ReportGoldenSamples.clock())

    private fun tracking(paceAt: (Double) -> Double) =
        ReportTracks.tracking(ReportTracks.route(RUN_START, List(60) { i -> Leg(30, paceAt(i * 0.5 + 0.25)) })).copy(completed = true)

    private fun chart(paceAt: (Double) -> Double) = PaceJudgementChartBuilder.build(start, tracking(paceAt), elevation = null)

    @Test
    fun `완만하게 처진 러닝은 출발 3분을 빼고 5분 평균 선을 함께 담는다`() {
        val chart = chart { m -> 438.0 + 28.0 * m / 30 }

        assertNotNull(chart)
        chart!!
        assertEquals(30, chart.points.size)
        assertEquals(3, chart.points.count { !it.judged })
        assertEquals(3.0, chart.startExcludedUntilMinute!!, 1e-6)
        assertEquals(470.0, chart.slowLimitSecPerKm, 1e-9)
        assertEquals(495.0, chart.collapseLimitSecPerKm, 1e-9)
        assertFalse(chart.collapsed)
        assertNull(chart.collapseStartMinute)
        assertTrue(chart.points.all { it.longPaceSecPerKm != null })
        // 고르게 처지는 선이라 가운데 창의 3분·5분 평균이 거의 같다.
        val middle = chart.points[15]
        assertEquals(middle.paceSecPerKm, middle.longPaceSecPerKm!!, 1.0)
    }

    @Test
    fun `후반에 크게 꺾인 러닝은 깊이 가드에 걸리고 판정 결과와 같다`() {
        val paceAt = { m: Double -> if (m < 20) 445.0 else 445.0 + (m - 20) * 7.5 }
        val chart = chart(paceAt)!!
        val result =
            engine.evaluate(start, TrackingResult(tracking(paceAt)), fatigue = null, elevation = null, kind = RunKind.MAINTENANCE)

        assertTrue(chart.collapsed)
        assertEquals(false, result.passed)
        // 5분 평균이 495초를 처음 넘는 판정 창의 분이다. 20분 뒤 7.5초씩 느려지므로 27분 언저리다.
        val firstOver = chart.points.first { it.judged && it.longPaceSecPerKm!! > chart.collapseLimitSecPerKm }
        assertEquals(firstOver.minute, chart.collapseStartMinute!!, 1e-9)
        assertTrue(chart.points.last().paceSecPerKm > chart.slowLimitSecPerKm)
    }

    @Test
    fun `그래프의 범위 밖 시간은 판정의 느린 시간과 같다`() {
        val paceAt = { m: Double -> if (m < 15) 450.0 else 480.0 }
        val chart = chart(paceAt)!!
        val result =
            engine.evaluate(start, TrackingResult(tracking(paceAt)), fatigue = null, elevation = null, kind = RunKind.MAINTENANCE)

        val slowMinutes = chart.points.count { it.judged && it.paceSecPerKm > chart.slowLimitSecPerKm + 1e-9 }
        assertEquals(result.slowOutMs, slowMinutes * 60_000L)
    }

    @Test
    fun `경로 색 창의 느림 시간은 판정의 느린 시간과 같고 출발 구간은 색이 없다`() {
        val paceAt = { m: Double -> if (m < 15) 450.0 else 480.0 }
        val chart = chart(paceAt)!!
        val result =
            engine.evaluate(start, TrackingResult(tracking(paceAt)), fatigue = null, elevation = null, kind = RunKind.MAINTENANCE)

        val slowMs = chart.spans.filter { it.tone == PaceTone.SLOW }.sumOf { it.endAt.toEpochMilli() - it.startAt.toEpochMilli() }
        assertEquals(result.slowOutMs, slowMs)
        assertNull(chart.spans.first().tone)
        // 창 안의 시각은 그 창 상태, 첫 창 앞 시각은 null이다.
        val lastSpan = chart.spans.last()
        assertEquals(lastSpan.tone, chart.toneAt(lastSpan.startAt.plusMillis(1_000)))
        assertNull(
            chart.toneAt(
                chart.spans
                    .first()
                    .startAt
                    .minusMillis(1_000),
            ),
        )
    }

    @Test
    fun `짧은 판정 구간도 그린다`() {
        val route = ReportTracks.route(RUN_START, List(16) { Leg(30, 447.0) })
        val chart = PaceJudgementChartBuilder.build(start, ReportTracks.tracking(route).copy(completed = true), elevation = null)!!

        assertEquals(8, chart.points.size)
        assertFalse(chart.collapsed)
    }

    @Test
    fun `옛 규칙으로 판정한 기록은 1분 창 그대로 그린다`() {
        val old = PaceJudgementChartBuilder.build(start, tracking { 447.0 }, elevation = null, ruleVersion = "report-1.0.0")!!

        assertEquals(30, old.points.size)
        assertTrue(old.points.all { it.judged })
        assertNull(old.startExcludedUntilMinute)
        assertEquals(465.0, old.slowLimitSecPerKm, 1e-9)
        assertFalse(PaceJudgementChartBuilder.usesWindowRules("009-1"))
        assertTrue(PaceJudgementChartBuilder.usesWindowRules("report-1.1.0"))
        assertTrue(PaceJudgementChartBuilder.usesWindowRules("report-2.0.0"))
    }

    @Test
    fun `러닝 끝 몇 초짜리 창은 그래프 점에서 빼고 판정에는 넣는다`() {
        // 30분을 7:27로 달린 뒤 마지막 6초만 5:00으로 튀었다.
        val legs = List(60) { Leg(30, 447.0) } + Leg(6, 300.0)
        val tracking = ReportTracks.tracking(ReportTracks.route(RUN_START, legs)).copy(completed = true)
        val chart = PaceJudgementChartBuilder.build(start, tracking, elevation = null)!!
        val result = engine.evaluate(start, TrackingResult(tracking), fatigue = null, elevation = null, kind = RunKind.MAINTENANCE)

        assertEquals(30, chart.points.size)
        // 이웃 창의 3분 평균에는 6초 구간이 조금 섞이지만(판정 값과 같다) 5:00으로 튄 점은 없다.
        assertTrue(chart.points.all { it.paceSecPerKm > 430.0 })
        assertEquals(27 * 60_000L + 6_000L, result.judgedMs)
    }

    @Test
    fun `선의 평균 길이는 새 규칙이 3분 옛 규칙이 1분이다`() {
        assertEquals(3, chart { 447.0 }!!.smoothingMinutes)
        assertEquals(
            1,
            PaceJudgementChartBuilder
                .build(
                    start,
                    tracking {
                        447.0
                    },
                    elevation = null,
                    ruleVersion = "report-1.0.0",
                )!!
                .smoothingMinutes,
        )
    }

    @Test
    fun `첫 측정과 목표 페이스 없는 기록은 그래프가 없다`() {
        val assessment = ReportStarts.start(RunKind.ASSESSMENT)
        val noTarget = ReportStarts.start(RunKind.MAINTENANCE, targetPace = null)

        assertNull(PaceJudgementChartBuilder.build(assessment, tracking { 447.0 }, elevation = null))
        assertNull(PaceJudgementChartBuilder.build(noTarget, tracking { 447.0 }, elevation = null))
    }
}
