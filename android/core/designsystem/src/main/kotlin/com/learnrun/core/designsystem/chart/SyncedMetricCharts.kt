package com.learnrun.core.designsystem.chart

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.theme.LearnRunTheme

/** 쌓인 차트가 같이 쓰는 커서 x(시간축 값). 누르거나 끌 때만 바뀌고, 차트는 그리기 단계에서만 읽는다. */
@Stable
class ChartCursorState(
    initial: Double? = null,
) {
    var x: Double? by mutableStateOf(initial)
    var activeKey: String? by mutableStateOf(null)

    fun clear() {
        x = null
        activeKey = null
    }

    fun select(
        value: Double,
        key: String,
    ) {
        x = value
        activeKey = key
    }
}

@Composable
fun rememberChartCursorState(initial: Double? = null): ChartCursorState = remember { ChartCursorState(initial) }

/**
 * 쌓인 차트 하나. [series]가 비거나 값이 하나도 없으면 차트 대신 [emptyText](없으면 기본 빈 문구)를 보인다.
 * [valueAt]은 커서 x에서 보일 값 문구다. 원본 값에서 찾아야 하고(009 FR-026), 값이 없으면 null.
 * 호출하는 쪽은 데이터가 바뀔 때만 새로 만들어야 한다. 같으면 그 차트는 다시 그리지 않는다.
 */
data class SyncedMetricChart(
    val key: String,
    val title: String,
    val series: List<LineChartSeries>,
    val contentDescription: String,
    val yAxis: ChartAxis = ChartAxis(),
    val yBands: List<ChartYBand> = emptyList(),
    val emptyText: String? = null,
    // 제목 옆 작은 설명(단위 등)과 제목 앞 색 점·커서 값 색. null이면 그리지 않거나 기본 색이다.
    val subtitle: String? = null,
    val accent: ChartColor? = null,
    val interruptions: List<ChartInterruption> = emptyList(),
    val bandLegend: List<ChartBandLegend> = emptyList(),
    val valueAt: (Double) -> String?,
) {
    internal val hasValues: Boolean get() = series.any { line -> line.points.any { it.y != null } }
}

object SyncedMetricChartsTestTags {
    const val CURSOR_TIME = "synced_chart_cursor_time"

    fun chart(key: String) = "synced_chart_$key"

    fun value(key: String) = "synced_chart_value_$key"

    fun empty(key: String) = "synced_chart_empty_$key"
}

/**
 * 지표별 작은 [LineChart]를 위아래로 쌓고 같은 x축([xRange])과 커서 하나([cursor])를 쓴다(009 FR-022·FR-023).
 * - 누르거나 가로로 끈 위치를 [cursor]에 올리고, 모든 차트가 그 x에 세로 커서를 그리며 제목 옆에 그 시각의 값을 보인다.
 * - 커서가 움직이면 커서 층과 값 글자만 다시 그린다. 선은 차트 데이터가 바뀔 때만 다시 만든다.
 * - y축 글자 폭이 달라도 plot 왼쪽을 맞춰 같은 시각이 같은 세로 위치에 오게 한다.
 * - [xBands]는 모든 차트에 같이 칠하고, y 범위 띠는 차트마다 [SyncedMetricChart.yBands]로 준다.
 * - [container]로 커서 시각 줄과 차트 하나하나를 감싼다(지표마다 카드 하나 등). 기본은 감싸지 않는다.
 * - [chartHeight]는 차트 하나의 높이다. 기본은 `chartHeight`다.
 */
@Composable
@OptIn(ExperimentalLayoutApi::class)
fun SyncedMetricCharts(
    charts: List<SyncedMetricChart>,
    xRange: ChartRange,
    xFormatter: (Double) -> String,
    modifier: Modifier = Modifier,
    xBands: List<ChartXBand> = emptyList(),
    cursor: ChartCursorState = rememberChartCursorState(),
    container: @Composable (content: @Composable () -> Unit) -> Unit = { it() },
    chartHeight: Dp = LearnRunTheme.sizes.chartHeight,
    timeWindow: ChartTimeWindow? = null,
    onWindowMoved: () -> Unit = {},
    selectionOnly: Boolean = false,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val typography = LearnRunTheme.typography
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val gap = with(density) { spacing.sm.toPx() }
    // 모든 차트의 y축 글자 중 가장 넓은 폭에 맞춰 plot 왼쪽을 정한다.
    val plotStart =
        remember(charts, typography.caption, density) {
            val widest =
                charts.filter { it.hasValues }.maxOfOrNull { chart ->
                    val range = chart.yAxis.range ?: chartRange(chart.series.flatMap { it.points }.mapNotNull { it.y })
                    axisTicks(range).maxOf { measurer.measure(chart.yAxis.formatter(it), typography.caption).size.width }
                } ?: 0
            with(density) { (widest + gap).toDp() }
        }
    val xAxis = remember(xRange, xFormatter) { ChartAxis(xRange, xFormatter) }
    val cursorX = remember(cursor) { { cursor.x } }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.md)) {
        if (!selectionOnly) {
            container {
                Text(
                    text = cursor.x?.let(xFormatter) ?: stringResource(R.string.chart_cursor_hint),
                    style = typography.caption,
                    color = colors.textSecondary,
                    modifier = Modifier.testTag(SyncedMetricChartsTestTags.CURSOR_TIME),
                )
            }
        }
        charts.forEach { chart ->
            container {
                Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        chart.accent?.let { accent ->
                            Box(Modifier.size(spacing.md).clip(LearnRunTheme.shapes.swatch).background(accent.resolve(colors)))
                        }
                        Text(chart.title, style = typography.label, color = colors.textPrimary)
                        chart.subtitle?.let { Text(it, style = typography.caption, color = colors.textSecondary) }
                        // 값 글자는 남은 폭의 끝에 붙여 그린다. 값이 없는 차트는 빈 자리만 둔다.
                        if (chart.hasValues) CursorValue(chart, cursor, selectionOnly, Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
                    }
                    if (!selectionOnly) CursorInterruption(chart, cursor)
                    if (chart.hasValues) {
                        LineChart(
                            series = chart.series,
                            contentDescription = chart.contentDescription,
                            modifier = Modifier.height(chartHeight).testTag(SyncedMetricChartsTestTags.chart(chart.key)),
                            xAxis = xAxis,
                            yAxis = chart.yAxis,
                            xBands = xBands,
                            yBands = chart.yBands,
                            cursorX = cursorX,
                            showMarkers = false,
                            describePoints = false,
                            plotStart = plotStart,
                            interruptions = chart.interruptions,
                        ) { plot ->
                            if (timeWindow == null) {
                                CursorInput(plot, cursor)
                            } else {
                                ChartWindowInput(plot, chart, cursor, timeWindow, onWindowMoved)
                            }
                            if (selectionOnly) SelectedChartNotice(chart, cursor, plot, xFormatter)
                        }
                        if (!selectionOnly && chart.bandLegend.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(spacing.md),
                                verticalArrangement = Arrangement.spacedBy(spacing.xs),
                            ) {
                                chart.bandLegend.forEach { item -> ChartBandLegendItem(item.color, item.label) }
                            }
                        }
                        if (!selectionOnly) ChartInterruptionNotices(chart.interruptions, xFormatter)
                    } else {
                        Text(
                            text = chart.emptyText ?: stringResource(R.string.chart_empty),
                            style = typography.body,
                            color = colors.textSecondary,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .background(colors.surface)
                                    .padding(spacing.lg)
                                    .testTag(SyncedMetricChartsTestTags.empty(chart.key)),
                        )
                    }
                }
            }
        }
    }
}

// 커서 값 글자만 커서를 읽어 다시 그린다. 글자가 바뀌어도 측정·배치는 다시 하지 않는다(ChartCursorText).
@Composable
private fun CursorValue(
    chart: SyncedMetricChart,
    cursor: ChartCursorState,
    selectionOnly: Boolean,
    modifier: Modifier,
) {
    val x = cursor.x
    ChartCursorText(
        text =
            x?.let { at ->
                if (chart.interruptions.any { at > it.start && at < it.end }) null else chart.valueAt(at)
            } ?: if (x == null) "" else stringResource(if (selectionOnly) R.string.chart_missing_dash else R.string.chart_cursor_no_value),
        // 색 점이 있는 차트는 값을 그 색으로 크게 쓴다.
        style = if (chart.accent != null) LearnRunTheme.typography.numberMedium else LearnRunTheme.typography.label,
        color = chart.accent?.resolve(LearnRunTheme.colors) ?: LearnRunTheme.colors.textStrong,
        modifier = modifier.testTag(SyncedMetricChartsTestTags.value(chart.key)),
    )
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.CursorInput(
    plot: ChartPlot,
    cursor: ChartCursorState,
) {
    val current by rememberUpdatedState(plot)

    fun toX(px: Float): Double {
        val bounds = current.bounds
        val ratio = ((px - bounds.left) / bounds.width).coerceIn(0f, 1f)
        return current.xRange.min + (current.xRange.max - current.xRange.min) * ratio
    }
    Box(
        Modifier
            .matchParentSize()
            .pointerInput(cursor) { detectTapGestures { cursor.x = toX(it.x) } }
            .pointerInput(cursor) {
                detectHorizontalDragGestures(onDragStart = { cursor.x = toX(it.x) }) { change, _ ->
                    change.consume()
                    cursor.x = toX(change.position.x)
                }
            },
    )
}

@Preview(name = "쌓인 차트 · 커서·띠·없음", widthDp = 390, heightDp = 900, showBackground = true)
@Composable
private fun SyncedMetricChartsPreview() {
    LearnRunTheme {
        val points = (0..60).map { it.toDouble() }
        SyncedMetricCharts(
            charts =
                listOf(
                    SyncedMetricChart(
                        key = "pace",
                        title = "페이스",
                        series = listOf(LineChartSeries("pace", "페이스", points.map { ChartPoint(it, 360.0 + (it % 7) * 5) })),
                        contentDescription = "페이스",
                        yBands = listOf(ChartYBand(365.0, 380.0, ChartBandColor.TARGET)),
                        valueAt = { "6'0\"" },
                    ),
                    SyncedMetricChart(
                        key = "cadence",
                        title = "케이던스",
                        series = listOf(LineChartSeries("cadence", "케이던스", points.map { ChartPoint(it, 168.0 + it % 5) })),
                        contentDescription = "케이던스",
                        valueAt = { "170 spm" },
                    ),
                    SyncedMetricChart("elevation", "고도", emptyList(), "고도", emptyText = "없음", valueAt = { null }),
                ),
            xRange = ChartRange(0.0, 60.0),
            xFormatter = { "${it.toInt()}분" },
            xBands = listOf(ChartXBand(0.0, 6.0, ChartBandColor.NEUTRAL), ChartXBand(40.0, 60.0, ChartBandColor.FATIGUE)),
            cursor = rememberChartCursorState(20.0),
        )
    }
}

@Preview(name = "지표 · 측정 끊김·일시정지", widthDp = 390, heightDp = 600, showBackground = true)
@Composable
private fun InterruptedMetricChartPreview() {
    LearnRunTheme {
        val before = ChartPoint(20.0, 360.0)
        val after = ChartPoint(40.0, 365.0)
        val interruptions =
            listOf(
                ChartInterruption(20.0, 40.0, ChartInterruptionKind.MISSING, before, after),
                ChartInterruption(70.0, 80.0, ChartInterruptionKind.PAUSED),
            )
        SyncedMetricCharts(
            charts =
                listOf(
                    SyncedMetricChart(
                        key = "pace",
                        title = "페이스",
                        contentDescription = "페이스 그래프",
                        series =
                            listOf(
                                LineChartSeries(
                                    "pace",
                                    "페이스",
                                    listOf(
                                        ChartPoint(0.0, 355.0),
                                        before,
                                        ChartPoint(30.0, null),
                                        after,
                                        ChartPoint(70.0, 350.0),
                                        ChartPoint(75.0, null),
                                        ChartPoint(80.0, 355.0),
                                        ChartPoint(100.0, 360.0),
                                    ),
                                    smooth = true,
                                ),
                            ),
                        interruptions = interruptions,
                        valueAt = { null },
                    ),
                ),
            xRange = ChartRange(0.0, 100.0),
            xFormatter = { "${it.toInt()}초" },
            cursor = rememberChartCursorState(30.0),
        )
    }
}
