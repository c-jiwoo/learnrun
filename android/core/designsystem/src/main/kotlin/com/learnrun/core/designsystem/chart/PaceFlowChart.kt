package com.learnrun.core.designsystem.chart

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTheme
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 판정 그래프 입력. x는 이동 시간(분), y는 페이스(초/km)다.
 *
 * @property points 판정에 쓴 이동 평균 페이스.
 * @property smoothingMinutes 선의 이동 평균 길이(분). 범례에 "N분 평균 페이스"로 쓴다. 옛 규칙 기록은 1이다.
 * @property startExcludedUntilMinute 판정에서 뺀 출발 구간 끝. 없으면 null.
 * @property trend 추세선 시작·끝. 판정 구간이 짧으면 null.
 */
data class PaceFlowChartModel(
    val points: List<ChartPoint>,
    val fastSecPerKm: Double,
    val slowSecPerKm: Double,
    val startExcludedUntilMinute: Double? = null,
    val trend: Trend? = null,
    val smoothingMinutes: Int = 3,
) {
    data class Trend(
        val startMinute: Double,
        val startPaceSecPerKm: Double,
        val endMinute: Double,
        val endPaceSecPerKm: Double,
    ) {
        /** 끝 속도가 시작보다 느려진 비율. 음수면 빨라졌다. */
        val slowdownRatio: Double get() = 1 - startPaceSecPerKm / endPaceSecPerKm
    }
}

object PaceFlowChartTestTags {
    const val CHART = "pace_flow_chart"
    const val SUMMARY = "pace_flow_summary"
}

/**
 * 판정 그래프(009 FR-041). 목표 페이스 범위 띠 위에 판정에 쓴 3분 평균 페이스와 추세선을 겹치고, 판정에서 뺀 출발 구간은 회색 띠로 둔다.
 * 위에는 추세선 한 줄 요약을 쓴다. 판정을 다시 하지 않고 이미 계산한 값을 그리기만 한다. 카드는 호출하는 쪽이 감싼다.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PaceFlowChart(
    model: PaceFlowChartModel,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val time = LocalTimeFormatter.current
    val lineLabel = stringResource(R.string.pace_flow_line, model.smoothingMinutes)
    val trendLabel = stringResource(R.string.pace_flow_trend)
    val minuteFormat = stringResource(R.string.pace_flow_minute)
    val series =
        remember(model, lineLabel, trendLabel) {
            buildList {
                add(LineChartSeries(KEY_LINE, lineLabel, model.points, color = ChartColor.PRIMARY, smooth = true))
                model.trend?.let {
                    add(
                        LineChartSeries(
                            KEY_TREND,
                            trendLabel,
                            listOf(ChartPoint(it.startMinute, it.startPaceSecPerKm), ChartPoint(it.endMinute, it.endPaceSecPerKm)),
                            color = ChartColor.NEUTRAL,
                        ),
                    )
                }
            }
        }
    val yRange = remember(model) { model.yRange() }
    val xRange = remember(model) { ChartRange(0.0, maxOf(model.points.maxOfOrNull { it.x + HALF_WINDOW } ?: 1.0, 1.0)) }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        model.trend?.let { trend ->
            Text(
                trendSummary(trend, time::pace),
                // 한국어 문장이 단어 중간("느/려졌어요")에서 끊기지 않게 어절 단위로 줄을 바꾼다. 어절 규칙은 글자 로케일을 따르므로 한국어로 둔다.
                style =
                    LearnRunTheme.typography.body.copy(
                        lineBreak = LineBreak.Paragraph.copy(wordBreak = LineBreak.WordBreak.Phrase),
                        localeList = LocaleList("ko-KR"),
                    ),
                color = colors.textPrimary,
                modifier = Modifier.testTag(PaceFlowChartTestTags.SUMMARY),
            )
        }
        LineChart(
            series = series,
            contentDescription = stringResource(R.string.pace_flow_description, model.smoothingMinutes),
            modifier = Modifier.fillMaxWidth().height(LearnRunTheme.sizes.chartHeight).testTag(PaceFlowChartTestTags.CHART),
            xAxis = ChartAxis(range = xRange, formatter = { minuteFormat.format(it.roundToInt()) }),
            yAxis = ChartAxis(range = yRange, formatter = time::pace, reversed = true),
            xBands = listOfNotNull(model.startExcludedUntilMinute?.let { ChartXBand(0.0, it, ChartBandColor.NEUTRAL) }),
            yBands = listOf(ChartYBand(model.fastSecPerKm, model.slowSecPerKm, ChartBandColor.TARGET)),
            showMarkers = false,
            describePoints = false,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.md), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
            PaceFlowLineLegend(ChartColor.PRIMARY, lineLabel)
            if (model.trend != null) PaceFlowLineLegend(ChartColor.NEUTRAL, trendLabel)
            ChartBandLegendItem(ChartBandColor.TARGET, stringResource(R.string.pace_flow_target))
            if (model.startExcludedUntilMinute != null) {
                ChartBandLegendItem(ChartBandColor.NEUTRAL, stringResource(R.string.pace_flow_start_excluded))
            }
        }
    }
}

/** 추세 한 줄 요약. 시작·끝 페이스와 느려지거나 빨라진 비율. 2% 안이면 고르게 달렸다고 쓴다. */
@Composable
private fun trendSummary(
    trend: PaceFlowChartModel.Trend,
    pace: (Double?) -> String,
): String {
    val percent = (abs(trend.slowdownRatio) * 100).roundToInt()
    val from = pace(trend.startPaceSecPerKm)
    val to = pace(trend.endPaceSecPerKm)
    return when {
        abs(trend.slowdownRatio) < EVEN_RATIO -> stringResource(R.string.pace_flow_summary_even, from, to)
        trend.slowdownRatio > 0 -> stringResource(R.string.pace_flow_summary_slower, from, to, percent)
        else -> stringResource(R.string.pace_flow_summary_faster, from, to, percent)
    }
}

@Composable
private fun PaceFlowLineLegend(
    color: ChartColor,
    label: String,
) {
    val colors = LearnRunTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs)) {
        Box(Modifier.size(LearnRunTheme.sizes.icon), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .width(LearnRunTheme.sizes.icon)
                    .height(LearnRunTheme.sizes.chartStroke)
                    .background(color.resolve(colors)),
            )
        }
        Text(label, style = LearnRunTheme.typography.caption, color = colors.textSecondary)
    }
}

// 선과 목표 범위가 모두 보이게 위아래로 여유를 둔다.
private fun PaceFlowChartModel.yRange(): ChartRange {
    val values =
        points.mapNotNull { it.y } + listOfNotNull(trend?.startPaceSecPerKm, trend?.endPaceSecPerKm) + listOf(fastSecPerKm, slowSecPerKm)
    val min = values.min() - Y_MARGIN_SEC
    val max = values.max() + Y_MARGIN_SEC
    return ChartRange(min, max)
}

private const val KEY_LINE = "pace"
private const val KEY_TREND = "trend"
private const val EVEN_RATIO = 0.02
private const val Y_MARGIN_SEC = 10.0
private const val HALF_WINDOW = 0.5

private fun previewModel(slowAt: (Int) -> Double) =
    PaceFlowChartModel(
        points = (0 until 30).map { ChartPoint(it + 0.5, slowAt(it)) },
        fastSecPerKm = 435.0,
        slowSecPerKm = 465.0,
        startExcludedUntilMinute = 3.0,
    )

@Preview(name = "판정 그래프 · 완만한 처짐", widthDp = 390, showBackground = true)
@Composable
private fun PaceFlowChartSlowingPreview() {
    LearnRunTheme {
        LearnRunCard {
            PaceFlowChart(previewModel { 438.0 + 28.0 * it / 30 }.copy(trend = PaceFlowChartModel.Trend(3.5, 441.0, 29.5, 465.0)))
        }
    }
}

@Preview(name = "판정 그래프 · 후반 꺾임", widthDp = 390, showBackground = true)
@Composable
private fun PaceFlowChartCollapsePreview() {
    LearnRunTheme {
        LearnRunCard {
            PaceFlowChart(
                previewModel { if (it < 20) 445.0 else 445.0 + (it - 20) * 7.5 }
                    .copy(trend = PaceFlowChartModel.Trend(3.5, 438.0, 29.5, 478.0)),
            )
        }
    }
}

@Preview(name = "판정 그래프 · 짧은 기록(추세선 없음)", widthDp = 390, showBackground = true)
@Composable
private fun PaceFlowChartShortPreview() {
    LearnRunTheme {
        LearnRunCard {
            PaceFlowChart(
                PaceFlowChartModel(
                    points = (0 until 8).map { ChartPoint(it + 0.5, 447.0 + it % 3) },
                    fastSecPerKm = 435.0,
                    slowSecPerKm = 465.0,
                ),
            )
        }
    }
}
