package com.learnrun.core.designsystem.chart

import androidx.compose.ui.geometry.Rect
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ChartGeometryTest {
    @Test
    fun `반전 축은 범위와 x를 유지하고 모든 y를 같은 중심선에 대칭시킨다`() {
        val range = ChartRange(400.0, 507.0)
        val normal = ChartPlot(Rect(10f, 20f, 210f, 120f), ChartRange(0.0, 600.0), range)
        val reversed = normal.copy(yReversed = true)
        assertEquals(range, reversed.yRange)
        assertEquals(20f, reversed.position(0.0, 400.0).y)
        assertEquals(120f, reversed.position(0.0, 507.0).y)
        // 표시 범위 밖의 출발 저속값도 데이터 변경 없이 아래쪽으로 나간다.
        assertTrue(reversed.position(0.0, 1_400.0).y > reversed.bounds.bottom)
        for (value in listOf(400.0, 430.0, 453.5, 480.0, 507.0, 1_400.0)) {
            val a = normal.position(123.0, value)
            val b = reversed.position(123.0, value)
            assertEquals(a.x, b.x)
            assertEquals(normal.bounds.top + normal.bounds.bottom, a.y + b.y, 0.001f)
        }
    }

    private val plot = ChartPlot(Rect(10f, 20f, 210f, 120f), ChartRange(0.0, 4.0), ChartRange(0.0, 10.0))

    @Test
    fun `계열 사이와 결측 양쪽에는 선을 만들지 않는다`() {
        val geometry =
            lineGeometry(
                listOf(
                    LineChartSeries(
                        "a",
                        "측정",
                        listOf(ChartPoint(0.0, 0.0), ChartPoint(1.0, 10.0), ChartPoint(2.0, null), ChartPoint(3.0, 5.0)),
                    ),
                    LineChartSeries("b", "다른 구성", listOf(ChartPoint(4.0, 10.0))),
                    LineChartSeries("c", "예상", listOf(ChartPoint(0.0, 5.0), ChartPoint(4.0, 5.0)), connectPoints = false),
                ),
                plot,
            )
        assertEquals(6, geometry.points.size)
        assertEquals(1, geometry.segments.size)
        assertEquals(
            10f,
            geometry.segments
                .single()
                .from.x,
        )
        assertEquals(
            120f,
            geometry.segments
                .single()
                .from.y,
        )
        assertEquals(
            60f,
            geometry.segments
                .single()
                .to.x,
        )
        assertEquals(
            20f,
            geometry.segments
                .single()
                .to.y,
        )
    }

    @Test
    fun `0 막대와 음수 막대는 같은 영점에서 시작하고 null 자리는 남긴다`() {
        val bars =
            barGeometry(
                listOf(BarChartItem("월", 0.0), BarChartItem("화", null), BarChartItem("수", -5.0)),
                ChartPlot(plot.bounds, ChartRange(0.0, 3.0), ChartRange(-10.0, 10.0)),
                gap = 4f,
                zeroHeight = 2f,
            )
        assertEquals(2, bars.size)
        assertEquals(2f, bars.first().rect.height)
        assertEquals(70f, bars.last().rect.top)
        assertEquals(95f, bars.last().rect.bottom)
        assertTrue(bars.last().rect.left > bars.first().rect.right + 60f)
    }

    @Test
    fun `한 점과 빈 데이터는 유한한 범위를 쓴다`() {
        assertEquals(5.0, chartRange(listOf(5.0)).let { (it.min + it.max) / 2 })
        assertTrue(chartRange(emptyList()).max > chartRange(emptyList()).min)
        val point = ChartPoint(2.0, 5.0)
        val singleton = ChartPlot(plot.bounds, chartRange(listOf(point.x)), chartRange(listOf(point.y!!)))
        assertEquals(plot.bounds.center, singleton.position(point.x, point.y!!))
    }

    @Test
    fun `음수 기록만 있어 영점이 맨 위여도 0 막대는 보인다`() {
        val bars =
            barGeometry(
                listOf(BarChartItem("0", 0.0), BarChartItem("음수", -5.0)),
                ChartPlot(plot.bounds, ChartRange(0.0, 2.0), ChartRange(-5.0, 0.0)),
                gap = 4f,
                zeroHeight = 2f,
            )
        assertEquals(20f, bars.first().rect.top)
        assertEquals(22f, bars.first().rect.bottom)
    }
}
