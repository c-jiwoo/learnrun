package com.learnrun.core.designsystem.chart

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import kotlin.math.abs

internal data class ChartCubic(
    val from: Offset,
    val control1: Offset,
    val control2: Offset,
    val to: Offset,
)

/** 극점에서는 접선을 수평으로 두고 각 구간의 제어점을 양 끝값 범위 안에 유지한다. */
internal fun smoothChartSegments(points: List<Offset>): List<ChartCubic> {
    if (points.size < 2) return emptyList()
    val slopes = points.zipWithNext { a, b -> if (b.x > a.x) (b.y - a.y) / (b.x - a.x) else 0f }

    fun tangent(index: Int): Float {
        val before = slopes.getOrNull(index - 1) ?: return slopes.first()
        val after = slopes.getOrNull(index) ?: return slopes.last()
        return if (before * after <= 0f) {
            0f
        } else if (abs(before) < abs(after)) {
            before
        } else {
            after
        }
    }
    return points.zipWithNext().mapIndexed { index, (a, b) ->
        val third = (b.x - a.x) / 3f
        ChartCubic(
            a,
            Offset(a.x + third, a.y + tangent(index) * third),
            Offset(b.x - third, b.y - tangent(index + 1) * third),
            b,
        )
    }
}

/** 계열·null로 나눈 조각마다 Path를 따로 만들어 다른 계열이나 공백을 가로질러 잇지 않는다. */
internal fun chartPaths(
    series: List<LineChartSeries>,
    plot: ChartPlot,
): List<Pair<ChartColor, Path>> =
    buildList {
        series.filter { it.connectPoints }.forEach { line ->
            val chunk = mutableListOf<Offset>()

            fun flush() {
                if (chunk.size > 1) {
                    val path =
                        Path().apply {
                            moveTo(chunk.first().x, chunk.first().y)
                            if (line.smooth) {
                                smoothChartSegments(chunk).forEach {
                                    cubicTo(it.control1.x, it.control1.y, it.control2.x, it.control2.y, it.to.x, it.to.y)
                                }
                            } else {
                                chunk.drop(1).forEach { lineTo(it.x, it.y) }
                            }
                        }
                    add(line.color to path)
                }
                chunk.clear()
            }
            line.points.sortedBy { it.x }.forEach { point ->
                if (point.y == null) flush() else chunk += plot.position(point.x, point.y)
            }
            flush()
        }
    }
