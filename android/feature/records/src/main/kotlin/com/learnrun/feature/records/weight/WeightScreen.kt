package com.learnrun.feature.records.weight

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.chart.ChartAxis
import com.learnrun.core.designsystem.chart.ChartMarker
import com.learnrun.core.designsystem.chart.ChartPoint
import com.learnrun.core.designsystem.chart.LineChart
import com.learnrun.core.designsystem.chart.LineChartSeries
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.core.designsystem.component.LearnRunTopBar
import com.learnrun.core.designsystem.component.LocalNavIslandInset
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.records.WeightComparisonState
import com.learnrun.core.domain.records.WeightRecordSource
import com.learnrun.feature.records.R
import com.learnrun.feature.records.SINGLE_DATE_PADDING_DAYS
import com.learnrun.feature.records.singleDateRange
import java.time.LocalDate
import java.util.Locale

@Composable
fun WeightRoute(
    viewModel: WeightViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    WeightScreen(state, onBack, viewModel::toggleExpanded, viewModel::openInput, viewModel::retry)
    state.input?.let {
        WeightInputDialog(it, viewModel::editDate, viewModel::editTime, viewModel::editKg, viewModel::save, viewModel::closeInput)
    }
}

@Composable
fun WeightScreen(
    state: WeightState,
    onBack: () -> Unit,
    onToggle: () -> Unit,
    onInput: () -> Unit,
    onRetry: () -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    // 성장세 화면과 같은 틀: 공용 상단 바(이전 화살표) 아래 화면 폭을 채운 카드를 같은 간격으로 쌓는다.
    Column(
        Modifier
            .fillMaxSize()
            .background(LearnRunTheme.colors.screen)
            .verticalScroll(rememberScrollState())
            // 하단 메뉴 아일랜드가 본문 위에 떠 있으므로 마지막 내용이 아일랜드에 가리지 않게 그 높이만큼 더 띄운다.
            .padding(top = spacing.lg, bottom = spacing.lg + LocalNavIslandInset.current),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        LearnRunTopBar(title = stringResource(R.string.weight_title), onBack = onBack)
        Column(
            Modifier.padding(horizontal = spacing.screenHorizontal),
            verticalArrangement = Arrangement.spacedBy(spacing.section),
        ) {
            WeightCards(state, onToggle, onInput, onRetry)
        }
    }
}

@Composable
private fun WeightCards(
    state: WeightState,
    onToggle: () -> Unit,
    onInput: () -> Unit,
    onRetry: () -> Unit,
) {
    val cardArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md)
    LearnRunCard(Modifier.fillMaxWidth(), verticalArrangement = cardArrangement) {
        WeightText(stringResource(R.string.weight_calories_title), title = true)
        val summary = state.summary
        if (summary != null) {
            WeightText(stringResource(R.string.weight_calories, number(summary.weeklyCaloriesKcal)))
            if (summary.caloriesMissingCount >
                0
            ) {
                WeightText(stringResource(R.string.weight_calories_missing, summary.caloriesMissingCount))
            }
            if (summary.defaultWeightUsed) WeightText(stringResource(R.string.weight_default_basis))
        } else if (!state.summaryFailed) {
            WeightText(stringResource(R.string.weight_loading))
        }
        if (state.summaryFailed) {
            WeightText(stringResource(R.string.weight_load_error))
            LearnRunTextButton(stringResource(R.string.weight_retry), onRetry)
        }
    }
    // 체중 추이도 위 카드와 같은 폭·모양의 카드 안에 펼친다.
    LearnRunCard(Modifier.fillMaxWidth(), verticalArrangement = cardArrangement) {
        LearnRunTextButton(
            stringResource(if (state.expanded) R.string.weight_collapse else R.string.weight_expand),
            onToggle,
            modifier = Modifier.testTag("weight_toggle"),
        )
        if (state.expanded) {
            LearnRunTextButton(stringResource(R.string.weight_input_open), onInput)
            val trend = state.trend
            when {
                state.trendFailed -> {
                    WeightText(stringResource(R.string.weight_load_error))
                    LearnRunTextButton(stringResource(R.string.weight_retry), onRetry)
                }

                trend == null -> {
                    WeightText(stringResource(R.string.weight_loading))
                }

                else -> {
                    if (trend.emptyGuide) {
                        WeightText(stringResource(R.string.weight_empty))
                    } else {
                        val manual = stringResource(R.string.weight_manual)
                        val health = stringResource(R.string.weight_health)
                        // 모양 범례는 Health Connect 체중이 하나라도 있을 때만 둔다. 직접 입력만 있으면 구분할 것이 없다.
                        if (trend.points.any { it.source != WeightRecordSource.MANUAL }) {
                            WeightText(stringResource(R.string.weight_legend))
                        }
                        val chartPoints =
                            trend.points.map { point ->
                                ChartPoint(
                                    point.localDate.toEpochDay().toDouble(),
                                    point.weightKg,
                                    "${point.localDate} ${if (point.source == WeightRecordSource.MANUAL) manual else health}",
                                    if (point.source == WeightRecordSource.MANUAL) ChartMarker.CIRCLE else ChartMarker.SQUARE,
                                )
                            }
                        LineChart(
                            series = listOf(LineChartSeries("daily-weight", stringResource(R.string.weight_trend), chartPoints)),
                            contentDescription = stringResource(R.string.weight_trend),
                            modifier = Modifier.testTag("weight_chart"),
                            xAxis =
                                ChartAxis(
                                    // 날짜가 하루뿐이면 앞뒤 3일만 보인다(S15P31E104-572).
                                    range = singleDateRange(chartPoints.map { it.x }, SINGLE_DATE_PADDING_DAYS.toDouble()),
                                    formatter = { axisDate(LocalDate.ofEpochDay(it.toLong())) },
                                ),
                            yAxis = ChartAxis(formatter = { "${number(it)} kg" }),
                        )
                    }
                    val comparison = trend.weeklyComparison
                    // 체중이 하나도 없으면 위 안내 한 줄만 두고 비교 부족 안내는 숨긴다.
                    if (comparison.state == WeightComparisonState.INSUFFICIENT) {
                        if (!trend.emptyGuide) WeightText(stringResource(R.string.weight_insufficient))
                    } else {
                        comparison.lastWeekKg?.let { WeightText(stringResource(R.string.weight_last_week, number(it))) }
                        comparison.thisWeekKg?.let { WeightText(stringResource(R.string.weight_this_week, number(it))) }
                    }
                }
            }
        }
    }
}

@Composable
private fun WeightText(
    text: String,
    title: Boolean = false,
) {
    Text(
        text,
        style = if (title) LearnRunTheme.typography.title else LearnRunTheme.typography.body,
        color = LearnRunTheme.colors.textPrimary,
    )
}

// 그래프 아래 날짜는 "11.12"처럼 월.일로 쓴다.
private fun axisDate(date: LocalDate): String = "${date.monthValue}.${date.dayOfMonth}"

private fun number(value: Double): String =
    if (value % 1.0 == 0.0) String.format(Locale.KOREA, "%.0f", value) else String.format(Locale.KOREA, "%.1f", value)
