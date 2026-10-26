package com.learnrun.core.designsystem.chart

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.theme.LearnRunTheme

/** key별 독립 계열. null은 점을 그리지 않고 선도 끊으며, 예상 계열은 connectPoints=false로 받는다. */
@Composable
fun LineChart(
    series: List<LineChartSeries>,
    contentDescription: String,
    modifier: Modifier = Modifier,
    xAxis: ChartAxis = ChartAxis(),
    yAxis: ChartAxis = ChartAxis(),
    overlay: @Composable BoxScope.(ChartPlot) -> Unit = {},
) {
    require(series.map { it.key }.distinct().size == series.size) { "계열 key는 중복될 수 없다" }
    val colors = LearnRunTheme.colors
    val sizes = LearnRunTheme.sizes
    val names = markerNames()
    val points = series.flatMap { it.points }.filter { it.y != null }
    val xRange = xAxis.range ?: chartRange(series.flatMap { it.points }.map { it.x })
    val yRange = yAxis.range ?: chartRange(points.map { it.y!! })
    val description =
        buildString {
            append(contentDescription)
            series.forEach { line ->
                line.points.filter { it.y != null }.forEach { point ->
                    append(
                        ". ${line.label}, ${point.label}: ${xAxis.formatter(
                            point.x,
                        )}, ${yAxis.formatter(point.y!!)}, ${names[point.marker]}",
                    )
                }
            }
        }
    ChartFrame(
        modifier = modifier,
        description = description,
        empty = points.isEmpty(),
        xRange = xRange,
        yRange = yRange,
        xLabels = axisTicks(xRange).map { it to xAxis.formatter(it) },
        yAxis = yAxis,
        chartSemantics = { plot ->
            val geometry = lineGeometry(series, plot)
            this[ChartSemantics.PointCount] = geometry.points.size
            this[ChartSemantics.SegmentCount] = geometry.segments.size
        },
        overlay = overlay,
    ) { plot ->
        val geometry = lineGeometry(series, plot)
        val radius = sizes.chartMarker.toPx() / 2
        clipRect(plot.bounds.left - radius, plot.bounds.top - radius, plot.bounds.right + radius, plot.bounds.bottom + radius) {
            geometry.segments.forEach {
                drawLine(it.color.resolve(colors), it.from, it.to, sizes.chartStroke.toPx(), StrokeCap.Round)
            }
            geometry.points.forEach { drawn ->
                val center = drawn.position
                val color = drawn.color.resolve(colors)
                when (drawn.point.marker) {
                    ChartMarker.CIRCLE -> {
                        drawCircle(color, radius, center)
                    }

                    ChartMarker.SQUARE -> {
                        drawRect(color, Offset(center.x - radius, center.y - radius), Size(radius * 2, radius * 2))
                    }

                    ChartMarker.DIAMOND -> {
                        drawPath(
                            Path().apply {
                                moveTo(center.x, center.y - radius)
                                lineTo(center.x + radius, center.y)
                                lineTo(center.x, center.y + radius)
                                lineTo(center.x - radius, center.y)
                                close()
                            },
                            color,
                        )
                    }
                }
            }
        }
    }
}

@Preview(name = "선 · 구성 분리·예상·출처", widthDp = 390, showBackground = true)
@Composable
private fun LineChartPreview() {
    LearnRunTheme {
        LineChart(
            series =
                listOf(
                    LineChartSeries("manual", "직접 입력", listOf(ChartPoint(1.0, 70.0), ChartPoint(2.0, 70.5, marker = ChartMarker.SQUARE))),
                    LineChartSeries(
                        "estimate",
                        "예상",
                        listOf(ChartPoint(3.0, 69.0, marker = ChartMarker.DIAMOND)),
                        connectPoints = false,
                        color = ChartColor.SECONDARY,
                    ),
                ),
            contentDescription = "체중 추이",
            yAxis = ChartAxis(formatter = { "$it kg" }),
        )
    }
}

@Preview(name = "선 · 한 점", widthDp = 390)
@Composable
private fun SinglePointPreview() {
    LearnRunTheme { LineChart(listOf(LineChartSeries("first", "첫 측정", listOf(ChartPoint(1.0, 10.0)))), "측정 지속 시간") }
}

@Preview(name = "선 · 빈 기록", widthDp = 390)
@Composable
private fun EmptyLineChartPreview() {
    LearnRunTheme { LineChart(emptyList(), "성장세") }
}
