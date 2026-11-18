package com.learnrun.core.designsystem.chart

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.theme.LearnRunColors
import com.learnrun.core.designsystem.theme.LearnRunTheme

internal fun ChartColor.resolve(colors: LearnRunColors): Color =
    when (this) {
        ChartColor.PRIMARY -> colors.primaryText
        ChartColor.SECONDARY -> colors.accentText
        ChartColor.POSITIVE -> colors.successText
        ChartColor.CAUTION -> colors.cautionText
        ChartColor.NEUTRAL -> colors.textSecondary
    }

// 띠는 겹쳐도 아래 띠가 보이게 반투명으로 칠한다(DESIGN.md 차트 설명).
internal const val CHART_BAND_ALPHA = 0.6f

internal fun ChartBandColor.resolve(colors: LearnRunColors): Color =
    when (this) {
        ChartBandColor.NEUTRAL -> colors.surfaceSunken.copy(alpha = CHART_BAND_ALPHA)
        ChartBandColor.MUTED -> colors.cardLip.copy(alpha = CHART_BAND_ALPHA)
        ChartBandColor.TARGET -> colors.paceInRange.background.copy(alpha = CHART_BAND_ALPHA)
        ChartBandColor.CAUTION -> colors.warningBackground.copy(alpha = CHART_BAND_ALPHA)
        ChartBandColor.FATIGUE -> colors.paceFast.background.copy(alpha = CHART_BAND_ALPHA)
    }

@Composable
internal fun markerNames(): Map<ChartMarker, String> =
    mapOf(
        ChartMarker.CIRCLE to stringResource(R.string.chart_marker_circle),
        ChartMarker.SQUARE to stringResource(R.string.chart_marker_square),
        ChartMarker.DIAMOND to stringResource(R.string.chart_marker_diamond),
    )

internal fun axisTicks(range: ChartRange): List<Double> = listOf(range.min, range.min + (range.max - range.min) / 2, range.max)

/**
 * 값 차이가 표시 단위(초·날짜)보다 작으면 눈금 여럿이 같은 글자가 된다(성장세 "10:00" 세 번, 같은 날짜 세 번).
 * 바로 앞 눈금과 글자가 같으면 빼서 한 번만 보이게 한다(S15P31E104-585).
 */
internal fun <T> List<Pair<T, String>>.withoutRepeatedText(): List<Pair<T, String>> =
    filterIndexed { index, (_, text) -> index == 0 || this[index - 1].second != text }

@Composable
internal fun ChartFrame(
    modifier: Modifier,
    description: String,
    empty: Boolean,
    xRange: ChartRange,
    yRange: ChartRange,
    xLabels: List<Pair<Double, String>>,
    yAxis: ChartAxis,
    chartSemantics: SemanticsPropertyReceiver.(ChartPlot) -> Unit,
    overlay: @Composable BoxScope.(ChartPlot) -> Unit,
    plotStart: Float = 0f,
    draw: DrawScope.(ChartPlot) -> Unit,
) {
    val colors = LearnRunTheme.colors
    val sizes = LearnRunTheme.sizes
    val style = LearnRunTheme.typography.caption
    val measurer = rememberTextMeasurer()
    val yTexts = axisTicks(yRange).map { it to yAxis.formatter(it) }.withoutRepeatedText()
    val yLabels = yTexts.map { it.first to measurer.measure(it.second, style) }
    // x 글자는 부르는 쪽이 정한다. 선 차트 눈금은 같은 글자를 이미 뺐고, 막대 라벨은 같아도 막대마다 둔다.
    val measuredX = xLabels.map { it.first to measurer.measure(it.second, style) }
    val padding = with(LocalDensity.current) { LearnRunTheme.spacing.lg.toPx() }
    val gap = with(LocalDensity.current) { LearnRunTheme.spacing.sm.toPx() }
    val axisWidth = with(LocalDensity.current) { sizes.chartStroke.toPx() / 2 }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    // plotStart: 여러 차트를 위아래로 쌓을 때 plot 왼쪽을 맞추려고 바깥에서 주는 최소 시작 위치(px).
    val left =
        maxOf(
            plotStart,
            padding,
            (yLabels.maxOfOrNull { it.second.size.width } ?: 0) + gap,
            (
                measuredX
                    .firstOrNull()
                    ?.second
                    ?.size
                    ?.width ?: 0
            ) / 2f,
        )
    val right =
        maxOf(
            left,
            canvasSize.width -
                maxOf(
                    padding,
                    (
                        measuredX
                            .lastOrNull()
                            ?.second
                            ?.size
                            ?.width ?: 0
                    ) / 2f,
                ),
        )
    val bottom = maxOf(padding, canvasSize.height - padding - (measuredX.maxOfOrNull { it.second.size.height } ?: 0) - gap)
    val plot = ChartPlot(Rect(left, padding, right, bottom), xRange, yRange, yReversed = yAxis.reversed)
    val emptyText = stringResource(R.string.chart_empty)
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .height(sizes.chartHeight)
                .clipToBounds()
                .background(colors.surface)
                .onSizeChanged { canvasSize = it }
                .semantics(mergeDescendants = true) {
                    contentDescription = if (empty) "$description. $emptyText" else description
                    this[ChartSemantics.PlotBounds] = plot.bounds
                    this[ChartSemantics.YReversed] = plot.yReversed
                    this[ChartSemantics.YAxisLabels] = yTexts.map { it.second }
                    this[ChartSemantics.XAxisLabels] = xLabels.map { it.second }
                    chartSemantics(plot)
                },
    ) {
        if (empty) {
            Text(emptyText, Modifier.align(Alignment.Center), color = colors.textSecondary, style = style)
        } else if (plot.bounds.width > 0f && plot.bounds.height > 0f) {
            // 축·축 글자·띠·선은 커서와 무관하다. 오프스크린 레이어에 담아 커서·선택만 바뀌는 프레임에서는 캐시를 그대로 합친다(S15P31E104-423).
            // 커서는 형제 노드인 overlay가 그리므로 이 레이어를 다시 그리지 않는다.
            Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
                drawLine(colors.textSecondary, plot.bounds.topLeft, plot.bounds.bottomLeft, axisWidth)
                drawLine(colors.textSecondary, plot.bounds.bottomLeft, plot.bounds.bottomRight, axisWidth)
                yLabels.forEach { (value, text) ->
                    drawText(
                        text,
                        colors.textSecondary,
                        Offset(
                            (left - gap - text.size.width).coerceAtLeast(0f),
                            plot.position(xRange.min, value).y - text.size.height / 2f,
                        ),
                    )
                }
                // 작은 차트에서는 겹치는 축 글자만 생략한다. 모든 원본 값은 접근성 설명에 남는다.
                var previousRight = Float.NEGATIVE_INFINITY
                measuredX.forEach { (value, text) ->
                    val x =
                        (plot.position(value, yRange.min).x - text.size.width / 2f)
                            .coerceIn(0f, (size.width - text.size.width).coerceAtLeast(0f))
                    if (x >= previousRight + gap) {
                        drawText(text, colors.textSecondary, Offset(x, bottom + gap))
                        previousRight = x + text.size.width
                    }
                }
                draw(plot)
            }
            overlay(plot)
        }
    }
}
