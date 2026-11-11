package com.learnrun.feature.report.charts

import com.learnrun.core.designsystem.chart.ChartRange
import com.learnrun.core.domain.report.chart.Metric
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

// S15P31E104-428: 페이스 변화가 1초 미만이면 축 글자 3개가 모두 같은 초로 반올림됐다.
class MetricAxisRangeTest {
    @Test
    fun `페이스 폭이 1초 미만이면 가운데 기준 30초 폭으로 넓힌다`() {
        val range = Metric.PACE.autoAxisRange(listOf(458.1, 458.4, 458.7))!!
        assertEquals(443.4, range.min, 1e-9)
        assertEquals(473.4, range.max, 1e-9)
    }

    @Test
    fun `값이 모두 같아도 최소 폭으로 넓힌다`() {
        assertEquals(ChartRange(345.0, 375.0), Metric.GAP.autoAxisRange(listOf(360.0, 360.0)))
        assertEquals(ChartRange(165.0, 175.0), Metric.CADENCE.autoAxisRange(listOf(170.0)))
        assertEquals(ChartRange(135.0, 145.0), Metric.HEART_RATE.autoAxisRange(listOf(140.0)))
    }

    @Test
    fun `고도만 0 아래로 넓히고 다른 지표는 0에서 시작한다`() {
        assertEquals(ChartRange(-5.0, 5.0), Metric.ELEVATION.autoAxisRange(listOf(0.0)))
        assertEquals(ChartRange(0.0, 10.0), Metric.CADENCE.autoAxisRange(listOf(0.0, 2.0)))
    }

    @Test
    fun `폭이 최소 폭 이상이면 값 범위 그대로 쓴다`() {
        assertEquals(ChartRange(330.0, 420.0), Metric.PACE.autoAxisRange(listOf(420.0, 330.0, 360.0)))
        assertEquals(ChartRange(10.0, 20.0), Metric.ELEVATION.autoAxisRange(listOf(10.0, 20.0)))
    }

    @Test
    fun `값이 없으면 null이다`() {
        assertNull(Metric.PACE.autoAxisRange(emptyList()))
        assertNull(Metric.PACE.autoAxisRange(listOf(Double.NaN)))
    }

    @Test
    fun `페이스 축은 위 가운데 아래 눈금이 30초 단위에 떨어진다`() {
        // 5'54"~8'18" → 5'30"~8'30", 가운데 7'00"
        assertEquals(ChartRange(330.0, 510.0), Metric.PACE.roundedAxisRange(ChartRange(354.0, 498.0)))
        // 폭이 단위의 홀수 배면 아래쪽을 한 칸 더 넓힌다: 6'00"~7'30" → 6'00"~8'00"
        assertEquals(ChartRange(360.0, 480.0), Metric.GAP.roundedAxisRange(ChartRange(365.0, 445.0)))
        // 최소 폭 30초 축도 60초 폭으로 맞춰 가운데가 단위에 떨어진다.
        assertEquals(ChartRange(420.0, 480.0), Metric.PACE.roundedAxisRange(ChartRange(443.4, 473.4)))
    }

    @Test
    fun `페이스 축 폭이 3분을 넘으면 1분 단위로 맞춘다`() {
        // 5'10"~9'50" → 5'00"~11'00" (5칸이라 한 칸 더해 6칸, 가운데 8'00")
        assertEquals(ChartRange(300.0, 660.0), Metric.PACE.roundedAxisRange(ChartRange(310.0, 590.0)))
    }

    @Test
    fun `페이스 외 지표 축은 바꾸지 않는다`() {
        val range = ChartRange(163.0, 177.0)
        assertEquals(range, Metric.CADENCE.roundedAxisRange(range))
        assertEquals(range, Metric.HEART_RATE.roundedAxisRange(range))
    }
}
