package com.learnrun.core.designsystem.chart

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.theme.LearnRunTheme

/** null은 자리를 보존한 채 생략한다. 0은 chartStroke 높이로 표시하되 원래 값 0으로 읽는다. */
@Composable
fun BarChart(
    bars: List<BarChartItem>,
    contentDescription: String,
    modifier: Modifier = Modifier,
    valueFormatter: (Double) -> String = { it.toString() },
    yAxis: ChartAxis = ChartAxis(formatter = valueFormatter),
    overlay: @Composable BoxScope.(ChartPlot) -> Unit = {},
) {
    val colors = LearnRunTheme.colors
    val sizes = LearnRunTheme.sizes
    val spacing = LearnRunTheme.spacing
    val values = bars.mapNotNull { it.value }
    val xRange = ChartRange(0.0, bars.size.coerceAtLeast(1).toDouble())
    // 막대는 항상 영점을 포함해 길이를 비교할 수 있게 한다.
    val yRange = yAxis.range?.let { ChartRange(minOf(0.0, it.min), maxOf(0.0, it.max)) } ?: chartRange(values, includeZero = true)
    val description =
        buildString {
            append(contentDescription)
            bars.forEach { bar -> bar.value?.let { append(". ${bar.label}: ${valueFormatter(it)}") } }
        }
    ChartFrame(
        modifier = modifier,
        description = description,
        empty = values.isEmpty(),
        xRange = xRange,
        yRange = yRange,
        xLabels = bars.mapIndexed { index, bar -> index + 0.5 to bar.label },
        yAxis = yAxis,
        chartSemantics = { this[ChartSemantics.BarCount] = values.size },
        overlay = overlay,
    ) { plot ->
        barGeometry(bars, plot, spacing.sm.toPx(), sizes.chartStroke.toPx()).forEach {
            drawRect(it.item.color.resolve(colors), it.rect.topLeft, it.rect.size)
        }
    }
}

@Preview(name = "막대 · 0과 결측", widthDp = 390, showBackground = true)
@Composable
private fun BarChartPreview() {
    LearnRunTheme {
        BarChart(
            listOf(
                BarChartItem("월", 3.0),
                BarChartItem("화", 0.0),
                BarChartItem("수", null),
                BarChartItem("목", 5.0),
                BarChartItem("금", 0.0),
                BarChartItem("토", 1.0),
                BarChartItem("일", 0.0),
            ),
            "요일별 거리",
            valueFormatter = { "$it km" },
        )
    }
}

@Preview(name = "막대 · 빈 기록", widthDp = 390)
@Composable
private fun EmptyBarChartPreview() {
    LearnRunTheme { BarChart(emptyList(), "요일별 거리") }
}
