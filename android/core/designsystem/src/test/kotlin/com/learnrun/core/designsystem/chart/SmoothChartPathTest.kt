package com.learnrun.core.designsystem.chart

import androidx.compose.ui.geometry.Offset
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SmoothChartPathTest {
    @Test
    fun `불규칙한 간격과 급격한 반전에서도 곡선은 양 끝값을 넘지 않는다`() {
        val points = listOf(Offset(0f, 8f), Offset(1f, 10f), Offset(20f, 0f), Offset(21f, 9f), Offset(90f, 9f))
        val segments = smoothChartSegments(points)
        assertEquals(points.size - 1, segments.size)
        segments.forEach { segment ->
            val low = minOf(segment.from.y, segment.to.y)
            val high = maxOf(segment.from.y, segment.to.y)
            assertTrue(segment.control1.y in low..high)
            assertTrue(segment.control2.y in low..high)
            for (step in 0..100) {
                val t = step / 100f
                val u = 1 - t
                val y =
                    u * u * u * segment.from.y + 3 * u * u * t * segment.control1.y +
                        3 * u * t * t * segment.control2.y + t * t * t * segment.to.y
                assertTrue(y >= low - 0.0001f && y <= high + 0.0001f)
            }
        }
        assertEquals(segments[0].to.y, segments[0].control2.y)
        assertEquals(segments[1].from.y, segments[1].control1.y)
    }

    @Test
    fun `일정한 값과 한 점에는 가짜 굴곡이나 선을 추가하지 않는다`() {
        assertTrue(smoothChartSegments(listOf(Offset.Zero)).isEmpty())
        smoothChartSegments(listOf(Offset(0f, 7f), Offset(20f, 7f), Offset(40f, 7f))).forEach {
            assertEquals(7f, it.control1.y)
            assertEquals(7f, it.control2.y)
        }
    }
}
