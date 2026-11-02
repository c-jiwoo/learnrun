package com.learnrun.feature.report.charts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.chart.ChartAxis
import com.learnrun.core.designsystem.chart.ChartColor
import com.learnrun.core.designsystem.chart.ChartCursorState
import com.learnrun.core.designsystem.chart.ChartRange
import com.learnrun.core.designsystem.chart.ChartTimeControls
import com.learnrun.core.designsystem.chart.ChartTimeWindow
import com.learnrun.core.designsystem.chart.SyncedMetricChart
import com.learnrun.core.designsystem.chart.SyncedMetricCharts
import com.learnrun.core.designsystem.chart.rememberChartCursorState
import com.learnrun.core.designsystem.component.LearnRunAlertDialog
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunRoundIconButton
import com.learnrun.core.designsystem.component.LearnRunTopBar
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.report.chart.BandKind
import com.learnrun.core.domain.report.chart.ChartData
import com.learnrun.core.domain.report.chart.ChartWindowSeries
import com.learnrun.core.domain.report.chart.Metric
import com.learnrun.core.domain.report.chart.Series
import com.learnrun.core.domain.report.chart.TimeRange
import com.learnrun.feature.report.R
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** 지표 그래프 화면 상태. 기록을 Room에서 다시 읽을 때마다(나중에 채운 심박 포함) [Ready]가 새로 나온다. */
sealed interface MetricDetailUiState {
    data object Loading : MetricDetailUiState

    data object NotFound : MetricDetailUiState

    /** [heartRateRecorded]: 워치를 차고 달린 기록. 심박 값이 아직 없으면 심박 칸에 "없음"을 보인다. */
    data class Ready(
        val data: ChartData,
        val heartRateRecorded: Boolean,
        val sourceLabel: String? = null,
    ) : MetricDetailUiState
}

object MetricDetailTestTags {
    const val SCREEN = "report_metric_detail"

    fun band(kind: BandKind) = "report_metric_band_${kind.name}"
}

@Composable
fun MetricDetailRoute(
    viewModel: MetricDetailViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    MetricDetailScreen(state = state, onBack = onBack, modifier = modifier)
}

/**
 * "자세히 보기" 지표 그래프(FR-022~FR-028). 결과 화면과 011 기록 상세가 같은 화면을 연다.
 * 페이스·GAP·케이던스·고도(·심박)를 같은 시간축으로 쌓고, 누르거나 끈 시각의 값을 모든 지표에 함께 보인다.
 * 지표마다 차트 모델을 그 지표 데이터가 바뀔 때만 새로 만들어, 늦게 온 심박만 바뀌면 심박 차트만 다시 그린다.
 */
@Composable
fun MetricDetailScreen(
    state: MetricDetailUiState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    cursor: ChartCursorState = rememberChartCursorState(),
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val zone = LearnRunTheme.zones.forStage(1)
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .background(colors.screen)
                // 위쪽만 하늘색으로 옅게 물들인다.
                .background(Brush.verticalGradient(0f to zone.skyTop, SKY_FADE_STOP to colors.screen))
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .padding(horizontal = spacing.screenHorizontal)
                .padding(top = spacing.xxl * 2, bottom = spacing.xxl)
                .testTag(MetricDetailTestTags.SCREEN),
        verticalArrangement = Arrangement.spacedBy(spacing.lg),
    ) {
        var showHelp by remember { mutableStateOf(false) }
        LearnRunTopBar(
            title = stringResource(R.string.report_metrics_title),
            onBack = onBack,
            horizontalPadding = spacing.xxs,
            trailing = {
                LearnRunRoundIconButton(
                    com.learnrun.core.designsystem.R.drawable.ic_lucide_info,
                    stringResource(R.string.report_metrics_help_title),
                    { showHelp = true },
                )
            },
        )
        if (showHelp) {
            LearnRunAlertDialog(
                stringResource(R.string.report_metrics_help_title),
                stringResource(R.string.report_metrics_help_message),
                stringResource(R.string.report_metrics_help_close),
                onConfirm = { showHelp = false },
            )
        }
        when (state) {
            MetricDetailUiState.Loading -> {
                Text(stringResource(R.string.report_metrics_loading), style = LearnRunTheme.typography.body, color = colors.textSecondary)
            }

            MetricDetailUiState.NotFound -> {
                Text(stringResource(R.string.report_metrics_not_found), style = LearnRunTheme.typography.body, color = colors.textSecondary)
            }

            is MetricDetailUiState.Ready -> {
                state.sourceLabel?.let { Text(it, style = LearnRunTheme.typography.caption, color = colors.textSecondary) }
                MetricCharts(state, cursor)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MetricCharts(
    state: MetricDetailUiState.Ready,
    cursor: ChartCursorState,
) {
    val data = state.data
    val time = LocalTimeFormatter.current
    val fullRange = remember(data.timeAxis) { data.xRange() }
    var minutes by rememberSaveable(data.timeAxis.start, data.timeAxis.end) { mutableStateOf(10) }
    var start by rememberSaveable(data.timeAxis.start, data.timeAxis.end) { mutableStateOf(fullRange.min) }
    val window = remember(fullRange) { ChartTimeWindow(fullRange, minutes, start) }
    val visibleRange = window.range
    val paceRanges =
        listOf(Metric.PACE, Metric.GAP).associateWith { metric ->
            val source = data.series[metric]
            remember(source, data.bands, data.timeAxis) { source?.let { data.paceViewport(data.roundedSeries(it)) } }
        }
    val xFormatter = remember(time) { { seconds: Double -> time.elapsed((seconds.coerceAtLeast(0.0) * 1_000).roundToLong()) } }
    ChartTimeControls(
        rangeText = stringResource(R.string.report_metrics_time_range, xFormatter(visibleRange.min), xFormatter(visibleRange.max)),
        tenMinutes = window.minutes == 10,
        onTenMinutesChange = {
            window.selectMinutes(if (it) 10 else 5)
            minutes = window.minutes
            start = window.start
            cursor.clear()
        },
    )
    val metrics =
        buildList {
            addAll(listOf(Metric.PACE, Metric.GAP, Metric.CADENCE, Metric.ELEVATION))
            if (state.heartRateRecorded || data.series.containsKey(Metric.HEART_RATE)) add(Metric.HEART_RATE)
        }
    val charts = metrics.map { metric -> metricChart(data, metric, data.series[metric], paceRanges[metric], visibleRange) }
    val xBands = remember(data.bands, data.timeAxis) { data.timeBands() }
    // 커서 시각 줄과 지표마다 흰 카드 하나씩.
    SyncedMetricCharts(
        charts = charts,
        xRange = visibleRange,
        timeWindow = window,
        onWindowMoved = { start = window.start },
        selectionOnly = true,
        xFormatter = xFormatter,
        xBands = xBands,
        cursor = cursor,
        container = { content -> LearnRunCard(modifier = Modifier.fillMaxWidth()) { content() } },
        chartHeight = LearnRunTheme.sizes.chartHeight * CARD_CHART_RATIO,
    )
}

/** 지표 하나의 차트 모델. 그 지표 데이터·띠·시간축이 같으면 이전 모델을 그대로 쓴다. */
@Composable
private fun metricChart(
    data: ChartData,
    metric: Metric,
    series: Series?,
    focusedRange: ChartRange?,
    visibleRange: ChartRange,
): SyncedMetricChart {
    val time = LocalTimeFormatter.current
    val title = stringResource(metric.titleRes())
    val graph = stringResource(R.string.report_metric_graph, title)
    val none = stringResource(R.string.report_metrics_none)
    val cadenceFormat = stringResource(R.string.report_summary_cadence_value)
    val elevationFormat = stringResource(R.string.report_metric_elevation_value)
    val heartFormat = stringResource(R.string.report_metric_heart_rate_value)
    val format: (Double) -> String =
        remember(metric, time, cadenceFormat, elevationFormat, heartFormat) {
            when (metric) {
                Metric.PACE, Metric.GAP -> { value -> time.pace(value) }
                Metric.CADENCE -> { value -> cadenceFormat.format(value.roundToInt()) }
                Metric.ELEVATION -> { value -> elevationFormat.format(value.roundToInt()) }
                Metric.HEART_RATE -> { value -> heartFormat.format(value.roundToInt()) }
            }
        }
    val breaks = remember(series, data.bands, data.timeAxis) { data.interruptions(series) }
    val timeBreaks = remember(breaks, data.timeAxis) { breaks.map { TimeRange(data.instantAt(it.start), data.instantAt(it.end)) } }
    val prepared = remember(series, timeBreaks) { series?.let { ChartWindowSeries.prepare(it, timeBreaks) } }
    val rounded =
        remember(prepared, visibleRange) {
            prepared?.let {
                ChartWindowSeries.visible(
                    it,
                    TimeRange(data.instantAt(visibleRange.min), data.instantAt(visibleRange.max)),
                    timeBreaks,
                )
            }
        }
    val interruptions = remember(rounded, data.bands, data.timeAxis) { data.interruptions(rounded) }
    // 자동 y축도 전체 기록에서 고정해 좌우 이동 중 크기가 달라지지 않는다.
    val stableSource = remember(series, data.bands, data.timeAxis) { series?.let { data.roundedSeries(it) } }
    val stableRange =
        remember(stableSource, focusedRange) {
            focusedRange ?: stableSource?.display?.map { it.value }?.takeIf { it.isNotEmpty() }?.let { values ->
                val min = values.min()
                val max = values.max()
                val padding = if (min == max) maxOf(kotlin.math.abs(min) * 0.05, 1.0) else 0.0
                ChartRange(min - padding, max + padding)
            }
        }
    return remember(series, rounded, data.timeAxis, interruptions, title, format, stableRange) {
        SyncedMetricChart(
            key = metric.name,
            title = title,
            series = rounded?.let { listOf(data.lineSeries(it, title, interruptions).copy(color = metric.chartColor())) } ?: emptyList(),
            contentDescription = graph,
            yAxis = ChartAxis(range = stableRange, formatter = format, reversed = metric == Metric.PACE || metric == Metric.GAP),
            emptyText = none,
            accent = metric.chartColor(),
            interruptions = interruptions,
            // 커서 값은 줄인 점이 아니라 원본에서 찾는다(FR-026).
            valueAt = { seconds -> series?.valueAt(data.instantAt(seconds))?.value?.let(format) },
        )
    }
}

// 지표마다 선·색 점·커서 값 색을 따로 둔다.
private fun Metric.chartColor(): ChartColor =
    when (this) {
        Metric.PACE, Metric.CADENCE -> ChartColor.PRIMARY
        Metric.GAP -> ChartColor.SECONDARY
        Metric.ELEVATION -> ChartColor.POSITIVE
        Metric.HEART_RATE -> ChartColor.CAUTION
    }

private const val SKY_FADE_STOP = 0.12f

// 지표마다 카드를 따로 두므로 차트는 기본 높이의 0.6만 쓴다.
private const val CARD_CHART_RATIO = 0.6f

private fun Metric.titleRes(): Int =
    when (this) {
        Metric.PACE -> R.string.report_metric_pace
        Metric.GAP -> R.string.report_metric_gap
        Metric.CADENCE -> R.string.report_metric_cadence
        Metric.ELEVATION -> R.string.report_metric_elevation
        Metric.HEART_RATE -> R.string.report_metric_heart_rate
    }

private fun BandKind.labelRes(): Int =
    when (this) {
        BandKind.TARGET_RANGE -> R.string.report_band_target_range
        BandKind.FIRST_KM -> R.string.report_band_first_km
        BandKind.AFTER_FATIGUE -> R.string.report_band_after_fatigue
        BandKind.HEADWIND -> R.string.report_band_headwind
        BandKind.PAUSE -> R.string.report_band_pause
        BandKind.FAST -> R.string.report_band_fast
        BandKind.RECOVERY -> R.string.report_band_recovery
    }
