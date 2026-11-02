package com.learnrun.core.domain.report.chart

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.math.sin

class ChartWindowSeriesTest {
    private val start = Instant.parse("2026-11-02T00:00:00Z")

    @Test fun `two hour record retains detail per window and keeps raw values and gaps`() {
        val gap = TimeRange(start.plusSeconds(3500), start.plusSeconds(3520))
        val raw = (0..7200).filter { it !in 3501..3519 }.map { ChartPoint(start.plusSeconds(it.toLong()), 165.0 + 4 * sin(it / 7.0)) }
        val source = Series(Metric.CADENCE, raw.filterIndexed { index, _ -> index % 12 == 0 }, raw, listOf(gap))
        val prepared = ChartWindowSeries.prepare(source, listOf(gap))
        val result = ChartWindowSeries.visible(prepared, TimeRange(start.plusSeconds(3300), start.plusSeconds(3900)), listOf(gap))
        assertSame(raw, result.raw)
        assertSame(source.gaps, result.gaps)
        assertTrue(result.display.size in 550..600)
        assertTrue(result.display.all { it.at >= start.plusSeconds(3298) && it.at <= start.plusSeconds(3902) })
        assertTrue(result.display.none { it.at > gap.start && it.at < gap.end })
        assertNull(result.valueAt(start.plusSeconds(3510)))
        assertEquals(source.valueAt(start.plusSeconds(3600)), result.valueAt(start.plusSeconds(3600)))
        assertTrue(result.display.any { it.value > 168 })
        assertTrue(result.display.any { it.value < 162 })
    }

    @Test fun `smoothing never crosses interruption and window boundary does not change values`() {
        val gap = TimeRange(start.plusSeconds(30), start.plusSeconds(60))
        val raw = (0..90).filter { it <= 30 || it >= 60 }.map { ChartPoint(start.plusSeconds(it.toLong()), if (it <= 30) 100.0 else 200.0) }
        val source = Series(Metric.CADENCE, raw, raw, listOf(gap))
        val prepared = ChartWindowSeries.prepare(source, listOf(gap))
        val result = ChartWindowSeries.visible(prepared, TimeRange(start.plusSeconds(20), start.plusSeconds(70)), listOf(gap))
        assertEquals(100.0, result.display.first { it.at == gap.start }.value, 0.0001)
        assertEquals(200.0, result.display.first { it.at == gap.end }.value, 0.0001)
        assertTrue(result.display.all { point -> prepared.display.contains(point) })
    }
}
