package com.learnrun.core.designsystem.chart

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kotlin.math.abs

internal fun chartRange(
    values: List<Double>,
    includeZero: Boolean = false,
): ChartRange {
    val domain = if (includeZero) values + 0.0 else values
    val min = domain.minOrNull() ?: 0.0
    val max = domain.maxOrNull() ?: 1.0
    if (min < max) return ChartRange(min, max)
    val padding = maxOf(abs(min) * 0.05, 1.0)
    return ChartRange(min - padding, max + padding)
}

internal data class DrawnPoint(
    val position: Offset,
    val point: ChartPoint,
    val color: ChartColor,
)

internal data class DrawnSegment(
    val from: Offset,
    val to: Offset,
    val color: ChartColor,
)

internal data class LineGeometry(
    val points: List<DrawnPoint>,
    val segments: List<DrawnSegment>,
)

internal data class DrawnBar(
    val rect: Rect,
    val item: BarChartItem,
)

internal fun lineGeometry(
    series: List<LineChartSeries>,
    plot: ChartPlot,
): LineGeometry {
    val points = mutableListOf<DrawnPoint>()
    val segments = mutableListOf<DrawnSegment>()
    series.forEach { line ->
        var previous: Offset? = null
        line.points.sortedBy { it.x }.forEach { point ->
            val current = point.y?.let { plot.position(point.x, it) }
            if (current != null) {
                points += DrawnPoint(current, point, line.color)
                if (line.connectPoints) previous?.let { segments += DrawnSegment(it, current, line.color) }
            }
            // 결측 위치를 가로질러 측정한 것처럼 선을 채우지 않는다.
            previous = current
        }
    }
    return LineGeometry(points, segments)
}

internal fun barGeometry(
    bars: List<BarChartItem>,
    plot: ChartPlot,
    gap: Float,
    zeroHeight: Float,
): List<DrawnBar> {
    if (bars.isEmpty()) return emptyList()
    val slot = plot.bounds.width / bars.size
    val width = (slot - gap).coerceAtLeast(slot / 2)
    val baseline = plot.position(0.0, 0.0).y.coerceIn(plot.bounds.top, plot.bounds.bottom)
    return bars.mapIndexedNotNull { index, bar ->
        bar.value?.let { value ->
            val x = plot.bounds.left + slot * (index + 0.5f)
            val y = plot.position(0.0, value).y.coerceIn(plot.bounds.top, plot.bounds.bottom)
            val zeroTop = (baseline - zeroHeight).coerceAtLeast(plot.bounds.top)
            val top = if (value == 0.0) zeroTop else minOf(y, baseline)
            val bottom =
                if (value == 0.0) {
                    (zeroTop + zeroHeight).coerceAtMost(plot.bounds.bottom)
                } else {
                    maxOf(y, baseline)
                }
            DrawnBar(Rect(x - width / 2, top, x + width / 2, bottom), bar)
        }
    }
}
