package com.learnrun.feature.report.charts

import com.learnrun.core.designsystem.chart.ChartGapPosition
import com.learnrun.core.designsystem.chart.ChartInterruptionKind
import com.learnrun.core.domain.report.chart.Band
import com.learnrun.core.domain.report.chart.BandKind
import com.learnrun.core.domain.report.chart.ChartData
import com.learnrun.core.domain.report.chart.ChartPoint
import com.learnrun.core.domain.report.chart.Metric
import com.learnrun.core.domain.report.chart.Series
import com.learnrun.core.domain.report.chart.TimeRange
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class MetricChartMappingTest {
    @Test
    fun `파란 배경과 범례만 숨기고 원본 구간과 실제 상태 띠는 보존한다`() {
        val source = series()
        val chart =
            data(
                source,
                listOf(
                    Band(BandKind.TARGET_RANGE, at(0), at(60)),
                    Band(BandKind.FIRST_KM, at(0), at(40)),
                    Band(BandKind.HEADWIND, at(10), at(20)),
                ),
            )
        assertEquals(3, chart.bands.size)
        assertEquals(1, chart.timeBands().size)
        assertEquals(listOf(BandKind.HEADWIND), chart.legendKinds())
        assertEquals(source.raw, chart.series.getValue(Metric.PACE).raw)
    }

    @Test
    fun `실제 화면 매핑은 표시선만 보정하고 원본 커서와 공백 경계를 보존한다`() {
        val points = (0L..60L).map { ChartPoint(at(it), if (it < 30) 360.0 + (it % 2) * 10 else 500.0) }
        val source = Series(Metric.PACE, points, points, listOf(TimeRange(at(25), at(35))))
        val data = data(source)
        val rounded = data.roundedSeries(source)
        org.junit.jupiter.api.Assertions
            .assertSame(source.raw, rounded.raw)
        assertEquals(source.valueAt(at(20)), rounded.valueAt(at(20)))
        assertNull(rounded.valueAt(at(30)))
        assertTrue(rounded.display.filter { it.at < at(25) }.all { it.value < 371.0 })
        assertTrue(rounded.display.filter { it.at >= at(35) }.all { kotlin.math.abs(it.value - 500.0) < 1e-9 })
        assertTrue(rounded.display.none { it.at > at(25) && it.at < at(35) })
        assertTrue(rounded.display.single { it.at == at(20) }.value != source.raw.single { it.at == at(20) }.value)
    }

    private val start = Instant.parse("2026-10-30T00:00:00Z")

    private fun at(seconds: Long) = start.plusSeconds(seconds)

    private fun series(
        metric: Metric = Metric.PACE,
        gap: TimeRange? = TimeRange(at(20), at(40)),
    ): Series {
        val points = (0L..60L step 10).map { ChartPoint(at(it), 360.0 + it) }
        return Series(metric, points, points, listOfNotNull(gap))
    }

    private fun data(
        series: Series,
        bands: List<Band> = emptyList(),
    ) = ChartData(mapOf(series.metric to series), bands, TimeRange(start, at(60)))

    @Test
    fun `신호 공백은 점선만 연결하고 정상 지표와 원본 값은 유지한다`() {
        val pace = series()
        val data = data(pace)
        val gap = data.interruptions(pace).single()
        assertEquals(ChartInterruptionKind.MISSING, gap.kind)
        assertEquals(20.0, gap.bridgeStart!!.x)
        assertEquals(40.0, gap.bridgeEnd!!.x)
        assertTrue(gap.canDrawBridge)
        assertEquals(ChartGapPosition.INTERNAL, gap.gapPosition)
        assertNull(pace.valueAt(at(30)))
        assertEquals(7, pace.raw.size)
        assertTrue(data.lineSeries(pace, "페이스").smooth)
        assertFalse(data.lineSeries(pace, "페이스").points.any { it.x == 30.0 && it.y != null })
        assertTrue(data.interruptions(series(Metric.CADENCE, null)).isEmpty())
    }

    @Test
    fun `공백과 정지가 겹치면 정지를 우선하고 정지를 가로지르는 점선은 만들지 않는다`() {
        val series = series()
        val data = data(series, listOf(Band(BandKind.PAUSE, at(25), at(35))))
        val ranges = data.interruptions(series)
        assertEquals(
            listOf(ChartInterruptionKind.MISSING, ChartInterruptionKind.PAUSED, ChartInterruptionKind.MISSING),
            ranges.map { it.kind },
        )
        assertEquals(listOf(20.0 to 25.0, 25.0 to 35.0, 35.0 to 40.0), ranges.map { it.start to it.end })
        assertTrue(ranges.all { it.bridgeStart == null && it.bridgeEnd == null })
        assertTrue(ranges.none { it.canDrawBridge })
        assertFalse(data.lineSeries(series, "페이스").points.any { it.x == 30.0 && it.y != null })
    }

    @Test
    fun `양 끝값이 없으면 구간 안내만 남기고 측정값을 보충하면 공백이 사라진다`() {
        val points = listOf(ChartPoint(at(20), 360.0), ChartPoint(at(40), 370.0))
        val partial = Series(Metric.HEART_RATE, points, points, emptyList())
        val ranges = data(partial).interruptions(partial)
        assertEquals(listOf(0.0 to 20.0, 40.0 to 60.0), ranges.map { it.start to it.end })
        assertEquals(listOf(ChartGapPosition.LEADING, ChartGapPosition.TRAILING), ranges.map { it.gapPosition })
        assertTrue(ranges.none { it.canDrawBridge })
        assertTrue(ranges.all { it.bridgeStart == null && it.bridgeEnd == null })
        val missing = series()
        assertEquals(1, data(missing).interruptions(missing).size)
        val filled = missing.copy(gaps = emptyList())
        assertTrue(data(filled).interruptions(filled).isEmpty())
    }

    @Test
    fun `맞닿은 정지는 합치고 정지 중 샘플도 실선에서 제외한다`() {
        val series = series(gap = null)
        val data = data(series, listOf(Band(BandKind.PAUSE, at(10), at(20)), Band(BandKind.PAUSE, at(20), at(40))))
        val gap = data.interruptions(series).single()
        assertEquals(10.0, gap.start)
        assertEquals(40.0, gap.end)
        assertEquals(ChartInterruptionKind.PAUSED, gap.kind)
        assertNull(gap.bridgeStart)
        assertFalse(data.lineSeries(series, "페이스").points.any { it.x in listOf(20.0, 30.0) && it.y != null })
    }

    @Test
    fun `뒤쪽 공백은 표시 창의 점이 줄어도 원본 기준으로 보존한다`() {
        val raw = listOf(ChartPoint(at(0), 360.0), ChartPoint(at(20), 365.0), ChartPoint(at(40), 370.0))
        val source = Series(Metric.PACE, raw.take(2), raw, emptyList())
        val missing = data(source).interruptions(source).single()
        assertEquals(40.0 to 60.0, missing.start to missing.end)
        assertEquals(ChartGapPosition.TRAILING, missing.gapPosition)
        assertFalse(missing.canDrawBridge)
        assertNull(missing.bridgeStart)
        assertNull(missing.bridgeEnd)
    }

    @Test
    fun `정지에 맞닿은 중간 공백은 앞뒤 값이 있어도 연결하지 않는다`() {
        val source = series()
        val ranges = data(source, listOf(Band(BandKind.PAUSE, at(25), at(35)))).interruptions(source)
        val missing = ranges.filter { it.kind == ChartInterruptionKind.MISSING }
        assertEquals(listOf(20.0 to 25.0, 35.0 to 40.0), missing.map { it.start to it.end })
        assertTrue(missing.all { it.gapPosition == ChartGapPosition.INTERNAL })
        assertTrue(missing.none { it.canDrawBridge })
    }

    @Test
    fun `뒤쪽 공백이 정지로 나뉘어도 마지막 측정 후라는 정보는 유지한다`() {
        val raw = listOf(ChartPoint(at(0), 360.0), ChartPoint(at(40), 370.0))
        val source = Series(Metric.PACE, raw, raw, emptyList())
        val missing =
            data(source, listOf(Band(BandKind.PAUSE, at(45), at(50))))
                .interruptions(source)
                .filter { it.kind == ChartInterruptionKind.MISSING }
        assertEquals(listOf(40.0 to 45.0, 50.0 to 60.0), missing.map { it.start to it.end })
        assertTrue(missing.all { it.gapPosition == ChartGapPosition.TRAILING && !it.canDrawBridge })
    }
}
