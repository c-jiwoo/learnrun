package com.learnrun.core.designsystem.chart

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTheme
import kotlin.math.roundToInt

/**
 * 판정 그래프 입력. x는 이동 시간(분), y는 페이스(초/km)다.
 *
 * @property points 판정에 쓴 짧은 이동 평균(3분) 페이스. 목표 페이스 유지 비율을 세는 선이다.
 * @property longPoints 깊이 가드에 쓴 긴 이동 평균(5분) 페이스. 옛 규칙 기록처럼 없으면 빈 목록이다.
 * @property keepLimitSecPerKm 유지 기준(느린 쪽 + 여유). 짧은 이동 평균이 이보다 빠른 시간을 센다. 없으면 선을 긋지 않는다.
 * @property collapseLimitSecPerKm 후반 페이스 기준(깊이 가드). 긴 이동 평균이 이보다 느려지면 실패다. 없으면 선을 긋지 않는다.
 * @property smoothingMinutes 짧은 이동 평균 길이(분). 옛 규칙 기록은 1이다.
 * [fastSecPerKm]·[slowSecPerKm]은 목표 페이스 범위 띠다. 목표 페이스가 없는 실력 측정은 null이라 띠를 그리지 않는다.
 */
data class PaceFlowChartModel(
    val points: List<ChartPoint>,
    val fastSecPerKm: Double?,
    val slowSecPerKm: Double?,
    val longPoints: List<ChartPoint> = emptyList(),
    val keepLimitSecPerKm: Double? = null,
    val collapseLimitSecPerKm: Double? = null,
    val smoothingMinutes: Int = 3,
    val longSmoothingMinutes: Int = 5,
)

object PaceFlowChartTestTags {
    const val CHART = "pace_flow_chart"
    const val LEGEND = "pace_flow_legend"
}

/**
 * 판정 그래프(009 FR-041, 2026-11-16 변경). 목표 페이스 범위 띠 위에 짧은(3분)·긴(5분) 이동 평균 페이스 선과
 * 유지 기준·후반 페이스 기준 점선을 겹친다. 범례는 카드에 두지 않고 설명 창에서 [PaceFlowLegend]로 보인다.
 * 판정을 다시 하지 않고 이미 계산한 값을 그리기만 한다. 카드는 호출하는 쪽이 감싼다.
 */
@Composable
fun PaceFlowChart(
    model: PaceFlowChartModel,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val time = LocalTimeFormatter.current
    val lineLabel = stringResource(R.string.pace_flow_line, model.smoothingMinutes)
    val longLabel = stringResource(R.string.pace_flow_line, model.longSmoothingMinutes)
    val minuteFormat = stringResource(R.string.pace_flow_minute)
    val series =
        remember(model, lineLabel, longLabel) {
            buildList {
                if (model.longPoints.isNotEmpty()) {
                    add(LineChartSeries(KEY_LONG, longLabel, model.longPoints, color = ChartColor.SECONDARY, smooth = true))
                }
                add(LineChartSeries(KEY_LINE, lineLabel, model.points, color = ChartColor.PRIMARY, smooth = true))
            }
        }
    val yRange = remember(model) { model.yRange() }
    val xRange = remember(model) { ChartRange(0.0, maxOf(model.points.maxOfOrNull { it.x + HALF_WINDOW } ?: 1.0, 1.0)) }
    val limits =
        listOfNotNull(
            model.keepLimitSecPerKm?.let { it to colors.paceSlow.line },
            model.collapseLimitSecPerKm?.let { it to colors.cautionText },
        )
    val density = LocalDensity.current
    val dash =
        with(density) {
            Dash(LearnRunTheme.sizes.chartStroke.toPx(), LearnRunTheme.spacing.sm.toPx(), LearnRunTheme.spacing.xs.toPx())
        }
    LineChart(
        series = series,
        contentDescription =
            stringResource(
                if (model.fastSecPerKm != null &&
                    model.slowSecPerKm != null
                ) {
                    R.string.pace_flow_description
                } else {
                    R.string.pace_flow_description_no_target
                },
                model.smoothingMinutes,
            ),
        modifier = modifier.fillMaxWidth().height(LearnRunTheme.sizes.chartHeight).testTag(PaceFlowChartTestTags.CHART),
        xAxis = ChartAxis(range = xRange, formatter = { minuteFormat.format(it.roundToInt()) }),
        yAxis = ChartAxis(range = yRange, formatter = time::pace, reversed = true),
        yBands = model.targetBand()?.let { (fast, slow) -> listOf(ChartYBand(fast, slow, ChartBandColor.TARGET)) } ?: emptyList(),
        showMarkers = false,
        describePoints = false,
        overlay = { plot ->
            if (limits.isNotEmpty()) {
                Spacer(
                    Modifier.matchParentSize().drawBehind {
                        limits.forEach { (pace, color) -> dashedLimit(plot, pace, color, dash) }
                    },
                )
            }
        },
    )
}

private fun DrawScope.dashedLimit(
    plot: ChartPlot,
    pace: Double,
    color: Color,
    dash: Dash,
) {
    if (pace < plot.yRange.min || pace > plot.yRange.max) return
    val y = plot.position(plot.xRange.min, pace).y
    drawLine(
        color = color,
        start = Offset(plot.bounds.left, y),
        end = Offset(plot.bounds.right, y),
        strokeWidth = dash.stroke,
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash.on, dash.off)),
    )
}

private data class Dash(
    val stroke: Float,
    val on: Float,
    val off: Float,
)

/** 판정 그래프 범례. 카드에는 두지 않고 설명 창 맨 위에 둔다(2026-11-16). 숫자가 있는 기준은 그 기록의 값을 붙인다. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PaceFlowLegend(
    model: PaceFlowChartModel,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val time = LocalTimeFormatter.current
    FlowRow(
        modifier = modifier.testTag(PaceFlowChartTestTags.LEGEND),
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        PaceFlowLineLegend(ChartColor.PRIMARY.resolve(colors), stringResource(R.string.pace_flow_line, model.smoothingMinutes))
        if (model.longPoints.isNotEmpty()) {
            PaceFlowLineLegend(ChartColor.SECONDARY.resolve(colors), stringResource(R.string.pace_flow_line, model.longSmoothingMinutes))
        }
        if (model.targetBand() != null) ChartBandLegendItem(ChartBandColor.TARGET, stringResource(R.string.pace_flow_target))
        model.keepLimitSecPerKm?.let {
            PaceFlowLineLegend(colors.paceSlow.line, stringResource(R.string.pace_flow_keep_limit, time.pace(it)), dashed = true)
        }
        model.collapseLimitSecPerKm?.let {
            PaceFlowLineLegend(colors.cautionText, stringResource(R.string.pace_flow_collapse_limit, time.pace(it)), dashed = true)
        }
    }
}

@Composable
private fun PaceFlowLineLegend(
    color: Color,
    label: String,
    dashed: Boolean = false,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val sizes = LearnRunTheme.sizes
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
        Box(Modifier.size(sizes.icon), contentAlignment = Alignment.Center) {
            if (dashed) {
                Row(horizontalArrangement = Arrangement.spacedBy(spacing.xxs)) {
                    repeat(DASH_SEGMENTS) {
                        Box(Modifier.width(sizes.chartStroke * 2).height(sizes.chartStroke).background(color))
                    }
                }
            } else {
                Box(Modifier.width(sizes.icon).height(sizes.chartStroke).background(color))
            }
        }
        Text(label, style = LearnRunTheme.typography.caption, color = colors.textSecondary)
    }
}

private fun PaceFlowChartModel.targetBand(): Pair<Double, Double>? {
    val fast = fastSecPerKm ?: return null
    val slow = slowSecPerKm ?: return null
    return fast to slow
}

// 선과 목표 범위·기준선이 모두 보이게 위아래로 여유를 둔다.
private fun PaceFlowChartModel.yRange(): ChartRange {
    val values =
        (points + longPoints).mapNotNull { it.y } +
            listOfNotNull(keepLimitSecPerKm, collapseLimitSecPerKm, fastSecPerKm, slowSecPerKm)
    val min = values.min() - Y_MARGIN_SEC
    val max = values.max() + Y_MARGIN_SEC
    return ChartRange(min, max)
}

private const val KEY_LINE = "pace"
private const val KEY_LONG = "pace_long"
private const val Y_MARGIN_SEC = 10.0
private const val HALF_WINDOW = 0.5
private const val DASH_SEGMENTS = 3

private fun previewModel(paceAt: (Int) -> Double) =
    PaceFlowChartModel(
        points = (3 until 30).map { ChartPoint(it + 0.5, paceAt(it)) },
        longPoints = (3 until 30).map { ChartPoint(it + 0.5, paceAt(it) + 2) },
        fastSecPerKm = 435.0,
        slowSecPerKm = 465.0,
        keepLimitSecPerKm = 470.0,
        collapseLimitSecPerKm = 495.0,
    )

@Preview(name = "판정 그래프 · 완만한 처짐 + 범례", widthDp = 390, showBackground = true)
@Composable
private fun PaceFlowChartSlowingPreview() {
    LearnRunTheme {
        LearnRunCard {
            val model = previewModel { 438.0 + 28.0 * it / 30 }
            PaceFlowChart(model)
            PaceFlowLegend(model)
        }
    }
}

@Preview(name = "판정 그래프 · 후반 꺾임", widthDp = 390, showBackground = true)
@Composable
private fun PaceFlowChartCollapsePreview() {
    LearnRunTheme {
        LearnRunCard {
            PaceFlowChart(previewModel { if (it < 20) 445.0 else 445.0 + (it - 20) * 7.5 })
        }
    }
}

@Preview(name = "판정 그래프 · 옛 규칙(5분 선·기준선 없음)", widthDp = 390, showBackground = true)
@Composable
private fun PaceFlowChartLegacyPreview() {
    LearnRunTheme {
        LearnRunCard {
            PaceFlowChart(
                PaceFlowChartModel(
                    points = (0 until 8).map { ChartPoint(it + 0.5, 447.0 + it % 3) },
                    fastSecPerKm = 435.0,
                    slowSecPerKm = 465.0,
                    smoothingMinutes = 1,
                ),
            )
        }
    }
}

@Preview(name = "판정 그래프 · 실력 측정(목표 범위 없음)", widthDp = 390, showBackground = true)
@Composable
private fun PaceFlowChartAssessmentPreview() {
    LearnRunTheme {
        LearnRunCard {
            PaceFlowChart(
                PaceFlowChartModel(
                    points = (1 until 18).map { ChartPoint(it + 0.5, 433.0 + it % 4 * 3) },
                    fastSecPerKm = null,
                    slowSecPerKm = null,
                ),
            )
        }
    }
}
