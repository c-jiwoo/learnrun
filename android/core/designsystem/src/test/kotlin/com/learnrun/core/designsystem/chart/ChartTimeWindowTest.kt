package com.learnrun.core.designsystem.chart

import org.junit.Assert.assertEquals
import org.junit.Test

class ChartTimeWindowTest {
    @Test fun clamps_at_both_ends_and_keeps_center_when_switching() {
        val window = ChartTimeWindow(ChartRange(0.0, 2700.0))
        assertEquals(ChartRange(0.0, 600.0), window.range)
        window.moveTo(649.0)
        window.selectMinutes(5)
        assertEquals(ChartRange(799.0, 1099.0), window.range)
        window.moveTo(Double.MAX_VALUE)
        assertEquals(ChartRange(2400.0, 2700.0), window.range)
        window.selectMinutes(10)
        assertEquals(ChartRange(2100.0, 2700.0), window.range)
        window.moveTo(-100.0)
        assertEquals(0.0, window.start, 0.0)
        window.moveTo(Double.NaN)
        assertEquals(0.0, window.start, 0.0)
    }

    @Test fun short_record_and_nonzero_time_origin() {
        val window = ChartTimeWindow(ChartRange(20.0, 80.0))
        window.selectMinutes(5)
        window.moveTo(2000.0)
        assertEquals(ChartRange(20.0, 80.0), window.range)
    }
}
