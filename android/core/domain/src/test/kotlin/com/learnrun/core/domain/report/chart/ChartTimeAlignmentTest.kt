package com.learnrun.core.domain.report.chart

import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.HeartRateSource
import com.learnrun.core.domain.report.chart.ChartRuns.START
import com.learnrun.core.fixtures.report.ReportTracks
import com.learnrun.core.fixtures.report.ReportTracks.Leg
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.math.abs

// T062: FR-027 시각 맞춤. 심박 시각은 013이 휴대폰 기준으로 보정해 저장한 값이고 009는 다시 보정하지 않는다.
class ChartTimeAlignmentTest {
    private fun at(second: Long): Instant = START.plusSeconds(second)

    private fun nearestGapMs(
        target: Instant,
        axis: List<Instant>,
    ): Long = axis.minOf { abs(it.toEpochMilli() - target.toEpochMilli()) }

    @Test
    fun `워치가 3초 빠른 기록은 013이 보정해 저장한 시각 그대로 경로 점과 같은 축에 놓는다`() {
        // 워치 시계로 t+3초에 잰 심박을 013이 휴대폰 기준 t초(+0.4초 측정 지연)로 저장했다.
        val watchAheadMs = 3_000L
        val stored = ChartRuns.heartRates(0, 600, at = { START.plusMillis(it * 1_000 + 400) })
        val route = ReportTracks.route(START, listOf(Leg(600, 360.0)))
        val run = ChartRuns.run(ReportTracks.tracking(route).copy(heartRateSamples = stored), mode = RunMode.PHONE_WATCH)

        val data = ChartSeriesBuilder.build(run)
        val heart = data.series.getValue(Metric.HEART_RATE).raw

        // 저장값 그대로다. 3초를 한 번 더 빼거나 더하지 않는다.
        assertEquals(stored.map { it.at }, heart.map { it.at })
        val routeTimes = route.map { it.at }
        heart.forEach { assertTrue(nearestGapMs(it.at, routeTimes) <= 2_000, "${it.at}") }
        // 두 번 보정했다면 첫 심박이 출발 3초 전에 놓였을 것이다.
        assertTrue(heart.first().at.isAfter(START.minusMillis(watchAheadMs)))
        assertEquals(START.plusMillis(400), heart.first().at)
        // 커서 20분 근처: 같은 시각에 페이스와 심박을 함께 찾는다.
        val cursor = at(300)
        val pace = data.series.getValue(Metric.PACE).valueAt(cursor)!!
        val bpm = data.series.getValue(Metric.HEART_RATE).valueAt(cursor)!!
        assertTrue(abs(pace.at.toEpochMilli() - bpm.at.toEpochMilli()) <= 2_000)
    }

    @Test
    fun `워치만 기록은 워치 경로 점 시각을 축으로 쓴다`() {
        // 워치 시계로 기록한 경로와 심박. 휴대폰 시각이 없으므로 워치 시각이 축이다.
        val watchStart = START.plusSeconds(3)
        val route = ReportTracks.route(watchStart, listOf(Leg(600, 360.0)))
        val heartRates = ChartRuns.heartRates(0, 600, at = { watchStart.plusSeconds(it) })
        val run =
            ChartRuns.run(
                ReportTracks.tracking(route).copy(heartRateSamples = heartRates),
                mode = RunMode.WATCH,
                startedAt = watchStart,
            )

        val data = ChartSeriesBuilder.build(run)

        assertEquals(TimeRange(watchStart, route.last().at), data.timeAxis)
        assertEquals(
            route.drop(1).map { it.at },
            data.series
                .getValue(Metric.PACE)
                .raw
                .map { it.at },
        )
        assertEquals(
            heartRates.map { it.at },
            data.series
                .getValue(Metric.HEART_RATE)
                .raw
                .map { it.at },
        )
    }

    @Test
    fun `나중에 채운 심박도 저장 시각 그대로 같은 축에 들어가고 빈 구간이 사라진다`() {
        val route = ReportTracks.route(START, listOf(Leg(900, 360.0)))
        val gap = (600L until 660L).toSet()
        val live = ChartRuns.heartRates(0, 900, skip = gap)
        val before = ChartRuns.run(ReportTracks.tracking(route).copy(heartRateSamples = live), mode = RunMode.PHONE_WATCH)

        val first = ChartSeriesBuilder.build(before)
        assertEquals(listOf(TimeRange(at(599), at(660))), first.series.getValue(Metric.HEART_RATE).gaps)

        // 013이 끊긴 구간을 WATCH_RETRY로 채웠다. 저장 순서는 seq 순이다.
        val filled = ChartRuns.heartRates(600, 660, bpm = { 160 }, source = HeartRateSource.WATCH_RETRY)
        val after = before.copy(tracking = before.tracking.copy(heartRateSamples = (live + filled).sortedBy { it.seq }))

        val second = ChartSeriesBuilder.build(after)
        val heart = second.series.getValue(Metric.HEART_RATE)
        assertTrue(heart.gaps.isEmpty())
        assertEquals(900, heart.raw.size)
        assertEquals(filled.map { it.at }, heart.raw.filter { it.at >= at(600) && it.at < at(660) }.map { it.at })
        assertEquals(160.0, heart.valueAt(at(630))!!.value)
        // 다른 지표와 띠·시간축은 그대로다.
        assertEquals(first.series - Metric.HEART_RATE, second.series - Metric.HEART_RATE)
        assertEquals(first.bands, second.bands)
        assertEquals(first.timeAxis, second.timeAxis)
    }
}
