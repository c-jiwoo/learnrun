package com.learnrun.feature.records.weight

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.learnrun.core.designsystem.chart.ChartAxis
import com.learnrun.core.designsystem.chart.ChartMarker
import com.learnrun.core.designsystem.chart.ChartPoint
import com.learnrun.core.designsystem.chart.LineChart
import com.learnrun.core.designsystem.chart.LineChartSeries
import com.learnrun.core.designsystem.component.LearnRunAlertDialog
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.core.designsystem.component.LocalNavIslandInset
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.records.WeightComparisonState
import com.learnrun.core.domain.records.WeightRecordSource
import com.learnrun.feature.records.R
import com.learnrun.feature.records.SINGLE_DATE_PADDING_DAYS
import com.learnrun.feature.records.singleDateRange
import kotlinx.coroutines.awaitCancellation
import java.time.LocalDate
import java.util.Locale

@Composable
fun WeightRoute(
    viewModel: WeightViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(viewModel, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            viewModel.setVisible(true)
            try {
                awaitCancellation()
            } finally {
                viewModel.setVisible(false)
            }
        }
    }
    WeightScreen(state, onBack, viewModel::toggleExpanded, viewModel::openInput, viewModel::retry, viewModel::retryNotice)
    state.input?.let {
        WeightInputDialog(it, viewModel::editDate, viewModel::editTime, viewModel::editKg, viewModel::save, viewModel::closeInput)
    }
    if (state.visible && state.expanded && state.notice != null) {
        val candidate = checkNotNull(state.notice)
        var laidOut by remember(candidate) { mutableStateOf(false) }
        LaunchedEffect(candidate, owner, laidOut) {
            if (laidOut) {
                owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    withFrameNanos { }
                    viewModel.noticeVisible(candidate)
                }
            }
        }
        LearnRunAlertDialog(
            stringResource(R.string.weight_notice_title),
            stringResource(R.string.weight_notice),
            stringResource(R.string.weight_ok),
            viewModel::dismissNotice,
            modifier = Modifier.onGloballyPositioned { laidOut = true },
        )
    }
}

@Composable
fun WeightScreen(
    state: WeightState,
    onBack: () -> Unit,
    onToggle: () -> Unit,
    onInput: () -> Unit,
    onRetry: () -> Unit,
    onRetryNotice: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .background(LearnRunTheme.colors.screen)
            .verticalScroll(rememberScrollState())
            .padding(LearnRunTheme.spacing.screenHorizontal)
            // 하단 메뉴 아일랜드가 본문 위에 떠 있으므로 마지막 내용이 아일랜드에 가리지 않게 그 높이만큼 더 띄운다.
            .padding(bottom = LocalNavIslandInset.current),
        verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md),
    ) {
        LearnRunTextButton(stringResource(R.string.album_back), onBack)
        WeightText(stringResource(R.string.weight_title), title = true)
        LearnRunCard {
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
                    if (state.noticeFailed) {
                        WeightText(stringResource(R.string.weight_load_error))
                        LearnRunTextButton(stringResource(R.string.weight_retry), onRetryNotice)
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
