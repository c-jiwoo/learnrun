package com.learnrun.core.designsystem.chart

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.theme.LearnRunTheme

/**
 * key별 독립 계열. null은 점을 그리지 않고 선도 끊으며, 예상 계열은 connectPoints=false로 받는다.
 *
 * 009 지표 그래프용 옵션(기본값이면 011 기본형과 같다):
 * - [xBands]: x 구간 배경 띠, [yBands]: y 범위 배경 띠. 선 아래에 반투명으로 칠한다.
 * - [cursorX]: 바깥에서 주는 커서 x. 그리기 단계에서만 읽어 커서가 움직여도 선은 다시 만들지 않고 커서 층만 다시 그린다.
 * - [showMarkers]: false면 점 표시 없이 선만 그린다(점이 수백 개인 시계열).
 * - [describePoints]: false면 접근성 설명에 점마다의 값을 넣지 않고 [contentDescription]과 계열 이름만 쓴다.
 * - [plotStart]: 쌓인 차트끼리 plot 왼쪽을 맞출 때 쓰는 최소 시작 위치.
 */
@Composable
fun LineChart(
    series: List<LineChartSeries>,
    contentDescription: String,
    modifier: Modifier = Modifier,
    xAxis: ChartAxis = ChartAxis(),
    yAxis: ChartAxis = ChartAxis(),
    xBands: List<ChartXBand> = emptyList(),
    yBands: List<ChartYBand> = emptyList(),
    cursorX: (() -> Double?)? = null,
    showMarkers: Boolean = true,
    describePoints: Boolean = true,
    plotStart: Dp = 0.dp,
    interruptions: List<ChartInterruption> = emptyList(),
    overlay: @Composable BoxScope.(ChartPlot) -> Unit = {},
) {
    require(series.map { it.key }.distinct().size == series.size) { "계열 key는 중복될 수 없다" }
    val colors = LearnRunTheme.colors
    val sizes = LearnRunTheme.sizes
    val spacing = LearnRunTheme.spacing
    val allXBands =
        remember(xBands, interruptions) {
            val remaining =
                xBands.filterNot { band ->
                    band.color == ChartBandColor.MUTED &&
                        interruptions.any {
                            it.kind == ChartInterruptionKind.PAUSED && it.start <= band.start && it.end >= band.end
                        }
                }
            remaining +
                interruptions.map { interruption ->
                    val color = if (interruption.kind == ChartInterruptionKind.PAUSED) ChartBandColor.MUTED else ChartBandColor.CAUTION
                    ChartXBand(interruption.start, interruption.end, color)
                }
        }
    val names = markerNames()
    val points = series.flatMap { it.points }.filter { it.y != null }
    val xRange = xAxis.range ?: chartRange(series.flatMap { it.points }.map { it.x })
    val yRange = yAxis.range ?: chartRange(points.map { it.y!! })
    val description =
        buildString {
            append(contentDescription)
            series.forEach { line ->
                if (!describePoints) {
                    append(". ${line.label}")
                    return@forEach
                }
                line.points.filter { it.y != null }.forEach { point ->
                    append(
                        ". ${line.label}, ${point.label}: ${xAxis.formatter(
                            point.x,
                        )}, ${yAxis.formatter(point.y!!)}, ${names[point.marker]}",
                    )
                }
            }
        }
    // 선 Path는 계열이나 plot 크기가 바뀔 때만 다시 만든다.
    val cache = remember(series) { LineCache(series) }
    ChartFrame(
        modifier = modifier,
        description = description,
        empty = points.isEmpty(),
        xRange = xRange,
        yRange = yRange,
        // 눈금 셋이 같은 글자가 되면 한 번만 그린다. 막대 차트의 막대 라벨은 같아도 모두 그린다(S15P31E104-585).
        xLabels = axisTicks(xRange).map { it to xAxis.formatter(it) }.withoutRepeatedText(),
        yAxis = yAxis,
        chartSemantics = { plot ->
            val geometry = cache.geometry(plot)
            this[ChartSemantics.PointCount] = geometry.points.size
            this[ChartSemantics.SegmentCount] = geometry.segments.size
            this[ChartSemantics.XBandCount] = allXBands.size
            this[ChartSemantics.YBandCount] = yBands.size
        },
        overlay = { plot ->
            if (cursorX != null) {
                Spacer(
                    Modifier
                        .matchParentSize()
                        .drawWithContent {
                            drawContent()
                            val x = cursorX() ?: return@drawWithContent
                            if (x < plot.xRange.min || x > plot.xRange.max) return@drawWithContent
                            val px = plot.position(x, plot.yRange.min).x
                            drawLine(
                                colors.textPrimary,
                                Offset(px, plot.bounds.top),
                                Offset(px, plot.bounds.bottom),
                                sizes.chartStroke.toPx(),
                            )
                        },
                )
            }
            overlay(plot)
        },
        plotStart = with(LocalDensity.current) { plotStart.toPx() },
    ) { plot ->
        clipRect(plot.bounds.left, plot.bounds.top, plot.bounds.right, plot.bounds.bottom) {
            yBands.forEach { band ->
                val first = plot.position(plot.xRange.min, band.max).y
                val last = plot.position(plot.xRange.min, band.min).y
                val top = minOf(first, last)
                val bottom = maxOf(first, last)
                drawRect(band.color.resolve(colors), Offset(plot.bounds.left, top), Size(plot.bounds.width, bottom - top))
            }
            allXBands.forEach { band ->
                val left = plot.position(band.start, plot.yRange.min).x
                val right = plot.position(band.end, plot.yRange.min).x
                drawRect(band.color.resolve(colors), Offset(left, plot.bounds.top), Size(right - left, plot.bounds.height))
            }
        }
        val geometry = cache.geometry(plot)
        val radius = sizes.chartMarker.toPx() / 2
        // 지표 선에는 마커 여유 영역을 적용하지 않아 축 밖으로 선이 새지 않게 한다.
        val overflow = if (showMarkers) radius else 0f
        clipRect(plot.bounds.left - overflow, plot.bounds.top - overflow, plot.bounds.right + overflow, plot.bounds.bottom + overflow) {
            val stroke = Stroke(sizes.chartStroke.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            cache.paths(plot).forEach { (color, path) -> drawPath(path, color.resolve(colors), style = stroke) }
            interruptions.filter { it.canDrawBridge }.forEach { interruption ->
                val from = interruption.bridgeStart
                val to = interruption.bridgeEnd
                if (from?.y != null && to?.y != null) {
                    val a = plot.position(from.x, from.y)
                    val b = plot.position(to.x, to.y)
                    val length = (b - a).getDistance()
                    if (length <= 0f) return@forEach
                    // 짧은 공백에도 대시 3개와 빈 간격 2개가 들어가도록 패턴을 줄인다.
                    val dashLength = minOf(spacing.xs.toPx(), length / 5f)
                    val width = sizes.chartGapStroke.toPx()
                    val dash =
                        Stroke(width, cap = StrokeCap.Butt, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dashLength, dashLength)))
                    val path =
                        Path().apply {
                            moveTo(a.x, a.y)
                            lineTo(b.x, b.y)
                        }
                    drawPath(path, colors.surface, style = Stroke(width + spacing.xxs.toPx(), cap = StrokeCap.Butt))
                    drawPath(path, colors.cautionText, style = dash)
                }
            }
            if (!showMarkers) return@clipRect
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

// 같은 plot이면 마지막에 만든 좌표와 Path를 다시 쓴다. 그리기 스레드 하나에서만 부른다.
private class LineCache(
    private val series: List<LineChartSeries>,
) {
    private var plot: ChartPlot? = null
    private var geometry: LineGeometry = LineGeometry(emptyList(), emptyList())
    private var paths: List<Pair<ChartColor, Path>> = emptyList()

    fun geometry(plot: ChartPlot): LineGeometry {
        update(plot)
        return geometry
    }

    fun paths(plot: ChartPlot): List<Pair<ChartColor, Path>> {
        update(plot)
        return paths
    }

    private fun update(plot: ChartPlot) {
        if (plot == this.plot) return
        geometry = lineGeometry(series, plot)
        paths = chartPaths(series, plot)
        this.plot = plot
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
    LearnRunTheme { LineChart(listOf(LineChartSeries("first", "실력 측정", listOf(ChartPoint(1.0, 10.0)))), "측정 지속 시간") }
}

@Preview(name = "선 · 빈 기록", widthDp = 390)
@Composable
private fun EmptyLineChartPreview() {
    LearnRunTheme { LineChart(emptyList(), "성장세") }
}

@Preview(name = "선 · 띠·커서·점 없음", widthDp = 390, showBackground = true)
@Composable
private fun BandCursorLineChartPreview() {
    LearnRunTheme {
        LineChart(
            series = listOf(LineChartSeries("pace", "페이스", (0..60).map { ChartPoint(it.toDouble(), 360.0 + (it % 7) * 5) })),
            contentDescription = "페이스",
            xBands =
                listOf(
                    ChartXBand(0.0, 10.0, ChartBandColor.NEUTRAL),
                    ChartXBand(25.0, 30.0, ChartBandColor.CAUTION),
                    ChartXBand(40.0, 60.0, ChartBandColor.FATIGUE),
                ),
            yBands = listOf(ChartYBand(365.0, 380.0, ChartBandColor.TARGET)),
            cursorX = { 20.0 },
            showMarkers = false,
            describePoints = false,
        )
    }
}
