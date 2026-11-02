package com.learnrun.feature.report.charts

import com.learnrun.core.domain.report.chart.ChartData
import com.learnrun.core.domain.report.chart.ChartPoint
import com.learnrun.core.domain.report.chart.Metric
import com.learnrun.core.domain.report.chart.Series
import com.learnrun.core.domain.report.chart.TimeRange
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class PaceChartViewportTest {
    private val start = Instant.parse("2026-11-02T00:00:00Z")

    private fun point(
        ms: Long,
        value: Double,
    ) = ChartPoint(start.plusMillis(ms), value)

    private fun data(series: Series) = ChartData(mapOf(series.metric to series), emptyList(), TimeRange(start, start.plusSeconds(600)))

    private fun series(
        points: List<ChartPoint>,
        metric: Metric = Metric.PACE,
    ) = Series(metric, points, points, emptyList())

    @Test
    fun `짧은 시작 저속값 대신 주요 변화를 확대하되 원본과 커서 값은 유지한다`() {
        val points = (0L..600L).map { point(it * 1_000, if (it < 10) 1_400.0 else 450.0 + it % 15) }
        for (metric in listOf(Metric.PACE, Metric.GAP)) {
            val source = series(points, metric)
            val range = data(source).paceViewport(source)!!
            assertTrue(range.max - range.min < 100)
            assertTrue(range.min < 450 && range.max > 464)
            assertTrue(range.max < 1_400)
            assertSame(points, source.raw)
            assertEquals(1_400.0, source.valueAt(start.plusSeconds(2))!!.value)
        }
    }

    @Test
    fun `지속되는 느린 러닝 구간을 극단값처럼 숨기지 않는다`() {
        val source = series((0L..600L).map { point(it * 1_000, if (it in 100..300) 900.0 else 450.0) })
        assertNull(data(source).paceViewport(source))
    }

    @Test
    fun `밀집한 표본 수 대신 경과 시간으로 주요 범위를 구한다`() {
        val denseStart = (0L until 500).map { point(it * 10, 1_400.0) }
        val running = (5L..600L).map { point(it * 1_000, 450.0 + it % 15) }
        val source = series(denseStart + running)
        val range = data(source).paceViewport(source)
        assertNotNull(range)
        assertTrue(range!!.max < 500)
    }

    @Test
    fun `변화가 작거나 기록이 짧으면 불필요하게 확대하지 않는다`() {
        val steady = series((0L..600L).map { point(it * 1_000, 450.0) })
        assertNull(data(steady).paceViewport(steady))
        val short = series((0L..10L).map { point(it * 1_000, if (it == 0L) 1_400.0 else 450.0) })
        assertNull(data(short).paceViewport(short))
        val empty = series(emptyList())
        assertNull(data(empty).paceViewport(empty))
    }

    @Test
    fun `다른 지표와 측정 공백의 커서 처리는 변경하지 않는다`() {
        val points = (0L..600L).filter { it !in 200..300 }.map { point(it * 1_000, if (it < 10) 1_400.0 else 450.0 + it % 15) }
        val pace = series(points).copy(gaps = listOf(TimeRange(start.plusSeconds(199), start.plusSeconds(301))))
        assertNotNull(data(pace).paceViewport(pace))
        assertNull(pace.valueAt(start.plusSeconds(250)))
        for (metric in listOf(Metric.CADENCE, Metric.ELEVATION, Metric.HEART_RATE)) {
            val other = series(points, metric)
            assertNull(data(other).paceViewport(other))
        }
    }
}
