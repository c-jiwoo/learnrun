package com.learnrun.feature.records.growth

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.chart.ChartAxis
import com.learnrun.core.designsystem.chart.ChartColor
import com.learnrun.core.designsystem.chart.ChartMarker
import com.learnrun.core.designsystem.chart.ChartPoint
import com.learnrun.core.designsystem.chart.LineChart
import com.learnrun.core.designsystem.chart.LineChartSeries
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunChoiceButton
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.records.GrowthMetric
import com.learnrun.core.domain.records.GrowthPoint
import com.learnrun.core.domain.records.GrowthSeries
import com.learnrun.core.domain.records.GrowthValueState
import com.learnrun.core.domain.records.GrowthView
import com.learnrun.core.domain.records.SeriesKey
import com.learnrun.feature.records.R
import com.learnrun.feature.records.SINGLE_DATE_PADDING_DAYS
import com.learnrun.feature.records.distanceText
import com.learnrun.feature.records.durationText
import com.learnrun.feature.records.fixedDurationText
import com.learnrun.feature.records.goalText
import com.learnrun.feature.records.journeyStageText
import com.learnrun.feature.records.judgementTextRes
import com.learnrun.feature.records.list.RecordsMessage
import com.learnrun.feature.records.promotionTextRes
import com.learnrun.feature.records.singleDateRange
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlin.math.abs

@Composable
fun GrowthRoute(
    viewModel: GrowthViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    GrowthScreen(state, onBack, viewModel::selectAxis, viewModel::selectTargetDistance, viewModel::retry, viewModel::selectFixedDuration)
}

@Composable
fun GrowthScreen(
    state: GrowthState,
    onBack: () -> Unit,
    onSelectAxis: (Axis) -> Unit,
    onSelectDistance: (Double) -> Unit,
    onRetry: () -> Unit = {},
    onSelectFixedDuration: (Long) -> Unit = {},
) {
    val spacing = LearnRunTheme.spacing
    Column(
        Modifier
            .fillMaxSize()
            .background(LearnRunTheme.colors.screen)
            .verticalScroll(rememberScrollState())
            .padding(spacing.screenHorizontal)
            .testTag("records_growth"),
        verticalArrangement = Arrangement.spacedBy(spacing.section),
    ) {
        LearnRunTextButton("뒤로", onBack)
        GrowthTitle("성장세")
        val view = state.view
        when {
            state.failed -> {
                LearnRunCard {
                    RecordsMessage("성장세를 불러오지 못했어요")
                    LearnRunTextButton("다시 시도", onRetry)
                }
            }

            view == null -> {
                RecordsMessage("성장세를 불러오고 있어요")
            }

            else -> {
                LearnRunCard {
                    GrowthTitle("비교할 축")
                    RecordsMessage("이전 축의 기록도 골라 볼 수 있어요")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                        view.availableAxes.filter { it != Axis.WEIGHT }.forEach { axis ->
                            LearnRunChoiceButton(axisLabel(axis), axis == view.axis, { onSelectAxis(axis) })
                        }
                    }
                    if (view.axis == Axis.RECORD) {
                        GrowthTitle("목표 거리")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                            view.availableTargetDistancesMeters.forEach { distance ->
                                LearnRunChoiceButton(
                                    distanceText(distance),
                                    distance == view.targetDistanceMeters,
                                    { onSelectDistance(distance) },
                                )
                            }
                        }
                        RecordsMessage("실측 완주 기록은 시간이 짧을수록 좋아요")
                    }
                    if (view.axis == Axis.DURATION && view.availableFixedDurationsMs.isNotEmpty()) {
                        GrowthTitle(stringResource(R.string.growth_fixed_duration_title))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                            view.availableFixedDurationsMs.forEach { duration ->
                                LearnRunChoiceButton(
                                    fixedDurationText(duration),
                                    duration == view.fixedDurationMs,
                                    { onSelectFixedDuration(duration) },
                                )
                            }
                        }
                    }
                }
                if (view.series.all { it.points.isEmpty() }) {
                    RecordsMessage("비교할 기록이 아직 없어요")
                }
                if (view.axis == Axis.DURATION) {
                    GrowthTitle("측정 지속 시간")
                    val sustained = view.series.filter { it.key.metric == GrowthMetric.ASSESSMENT_SUSTAINED }
                    if (sustained.isEmpty()) RecordsMessage("측정 기록이 없어요")
                    sustained.forEach { GrowthSeriesCard(it) }
                    GrowthTitle("도전 이동 시간")
                    RecordsMessage("휴식을 제외한 전체 이동 시간이에요. 측정 지속 시간과 따로 봐요")
                    val challenges = view.series.filter { it.key.metric == GrowthMetric.CHALLENGE_MOVING }
                    if (challenges.isEmpty()) RecordsMessage("도전 기록이 없어요")
                    challenges.forEach { GrowthSeriesCard(it) }
                    val fixed = view.series.filter { it.key.metric == GrowthMetric.FIXED_TIME_DISTANCE }
                    if (fixed.isNotEmpty() || view.availableFixedDurationsMs.isNotEmpty()) {
                        GrowthTitle(stringResource(R.string.growth_fixed_time_distance_title))
                        RecordsMessage(stringResource(R.string.growth_fixed_time_distance_note))
                        if (fixed.isEmpty()) RecordsMessage(stringResource(R.string.growth_fixed_time_distance_empty))
                        fixed.forEach { GrowthSeriesCard(it) }
                    }
                } else {
                    if (view.axis == Axis.DISTANCE) RecordsMessage(stringResource(R.string.growth_previous_distance_note))
                    view.series.forEach { GrowthSeriesCard(it) }
                }
                if (view.axis == Axis.RECORD &&
                    view.series.none { series ->
                        series.key.metric == GrowthMetric.RECORD_ACTUAL &&
                            series.points.any { it.valueState == GrowthValueState.VALUE && it.value != null }
                    }
                ) {
                    RecordsMessage("실측 완주 기록이 없어요")
                }
                LadderHistoryList(view.ladderHistory, view.journeyKinds)
            }
        }
    }
}

/** 성장세 축 이름. `RECORD`는 거리 고정, `DISTANCE`는 새 스테이지 규칙 전 달리는 거리(이전 축)다. */
@Composable
internal fun axisLabel(axis: Axis): String =
    stringResource(
        when (axis) {
            Axis.DURATION -> R.string.growth_axis_duration
            Axis.DISTANCE -> R.string.growth_axis_previous_distance
            Axis.RECORD -> R.string.growth_axis_distance_fixed
            Axis.WEIGHT -> R.string.growth_axis_weight
        },
    )

@Composable
private fun stageText(
    point: GrowthPoint,
    stage: Int?,
): String = stage?.let { journeyStageText(point.journeyKind, it) } ?: stringResource(R.string.growth_stage_unknown)

@Composable
private fun seriesLabel(series: GrowthSeries): String =
    when (series.key.metric) {
        GrowthMetric.ASSESSMENT_SUSTAINED -> {
            "측정 지속 시간 · " +
                when (series.key.configuration) {
                    AssessmentConfiguration.WALK_RUN -> "걷기·달리기 혼합"
                    AssessmentConfiguration.COMFORTABLE -> "달리기 전용"
                    null -> "측정 구성 정보 없음"
                }
        }

        GrowthMetric.CHALLENGE_MOVING -> {
            "도전 이동 시간"
        }

        GrowthMetric.FIXED_TIME_DISTANCE -> {
            stringResource(R.string.growth_fixed_time_distance_series, fixedDurationText(series.key.fixedDurationMs))
        }

        GrowthMetric.DISTANCE -> {
            "달리는 거리"
        }

        GrowthMetric.RECORD_ACTUAL -> {
            "실측 완주 기록"
        }

        GrowthMetric.RECORD_ESTIMATE -> {
            "예상 기록"
        }
    }

/** 거리 값을 쓰는 지표. 나머지는 시간(ms)이다. */
private fun GrowthMetric.isDistance(): Boolean = this == GrowthMetric.DISTANCE || this == GrowthMetric.FIXED_TIME_DISTANCE

@Composable
private fun valueText(point: GrowthPoint): String =
    when (point.valueState) {
        GrowthValueState.CALCULATING -> {
            stringResource(R.string.growth_value_calculating)
        }

        // 고정 시간 안 거리는 행이 없으면 이동 시간이 고정 시간에 못 닿은 것이다. 총 거리로 채우지 않는다.
        GrowthValueState.INCOMPLETE -> {
            if (point.metric == GrowthMetric.FIXED_TIME_DISTANCE) {
                stringResource(R.string.growth_value_fixed_duration_not_reached)
            } else {
                "미완주"
            }
        }

        GrowthValueState.MISSING_MEASUREMENT_INFO -> {
            "측정 정보가 부족해요"
        }

        GrowthValueState.VALUE -> {
            point.value?.let {
                if (point.metric.isDistance()) distanceText(it) else durationText(it.toLong())
            } ?: "정보 없음"
        }
    }

private fun pointLabel(point: GrowthPoint): String =
    listOfNotNull(
        if (point.isFirstValid) "첫 측정" else null,
        if (point.isLatestValid) "최근 측정" else null,
        if (point.metric == GrowthMetric.RECORD_ESTIMATE) "예상" else null,
    ).joinToString(" · ")

private fun savedDateText(point: GrowthPoint): String = point.localDate?.toString() ?: "날짜 정보 없음"

private fun savedStartText(point: GrowthPoint): String {
    val date = point.localDate ?: return "시작 날짜 정보 없음"
    val zone = point.zoneId ?: return "시작 $date · 시간대 정보 없음"
    val time = point.at.atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm"))
    return "시작 $date $time ${zone.id}"
}

@Composable
private fun GrowthSeriesCard(series: GrowthSeries) {
    val label = seriesLabel(series)
    val points = series.points.sortedBy { it.at }
    var selected by remember(series.key) { mutableStateOf<String?>(null) }
    if (selected != null && points.none { "${it.sourceRunId}_${it.measurementId}" == selected }) {
        selected = null
    }
    LearnRunCard {
        GrowthTitle(label)
        if (points.count { it.valueState == GrowthValueState.VALUE && it.value != null } == 1) {
            RecordsMessage("비교할 기록이 더 쌓이면 추이를 볼 수 있어요")
        }
        if (points.any { it.valueState == GrowthValueState.MISSING_MEASUREMENT_INFO }) {
            RecordsMessage("측정 정보가 부족한 기록은 비교 선에서 제외했어요")
        }
        LineChart(
            series =
                listOf(
                    LineChartSeries(
                        key = series.key.toString(),
                        label = label,
                        points =
                            points.map { point ->
                                ChartPoint(
                                    x = point.at.toEpochMilli().toDouble(),
                                    y = point.value.takeIf { point.valueState == GrowthValueState.VALUE },
                                    label = pointLabel(point),
                                    marker =
                                        when {
                                            point.metric == GrowthMetric.RECORD_ESTIMATE -> ChartMarker.DIAMOND
                                            point.isLatestValid -> ChartMarker.SQUARE
                                            else -> ChartMarker.CIRCLE
                                        },
                                )
                            },
                        connectPoints = series.connectPoints && series.key.metric != GrowthMetric.RECORD_ESTIMATE,
                        color = if (series.key.metric == GrowthMetric.RECORD_ESTIMATE) ChartColor.SECONDARY else ChartColor.PRIMARY,
                    ),
                ),
            contentDescription = label,
            modifier = Modifier.testTag("growth_chart_${series.key.metric}_${series.key.configuration}"),
            xAxis =
                ChartAxis(
                    range =
                        singleDateRange(
                            points.map { it.at.toEpochMilli().toDouble() },
                            Duration.ofDays(SINGLE_DATE_PADDING_DAYS).toMillis().toDouble(),
                        ),
                    formatter = {
                        // 눈금도 실제 기록의 저장 날짜를 쓴다. 중간 시각의 날짜를 추정하지 않는다.
                        points.minByOrNull { point -> abs(point.at.toEpochMilli().toDouble() - it) }?.let(::savedDateText)
                            ?: "날짜 정보 없음"
                    },
                ),
            yAxis =
                ChartAxis(formatter = {
                    if (series.key.metric.isDistance()) {
                        distanceText(it)
                    } else {
                        durationText(it.toLong())
                    }
                }),
        )
        points.forEach { point ->
            val key = "${point.sourceRunId}_${point.measurementId}"
            val judgement = judgementTextRes(point.judgementState)?.let { stringResource(it) }
            LearnRunTextButton(
                listOfNotNull(savedDateText(point), pointLabel(point).ifEmpty { null }, valueText(point), judgement).joinToString(" · "),
                { selected = if (selected == key) null else key },
                Modifier.testTag("growth_point_${point.sourceRunId}_${point.metric}"),
            )
            if (point.metric == GrowthMetric.RECORD_ESTIMATE) {
                RecordsMessage("예상 · 측정 거리 ${distanceText(point.estimateSourceDistanceMeters)}")
            }
            if (selected == key) PointDetails(point)
        }
    }
}

@Composable
private fun PointDetails(point: GrowthPoint) {
    RecordsMessage(savedStartText(point))
    RecordsMessage("저장된 값 · ${valueText(point)}")
    RecordsMessage(
        stringResource(
            R.string.growth_point_stage,
            stageText(point, point.stageNumbers?.current),
            stageText(point, point.stageNumbers?.selected),
        ),
    )
    RecordsMessage(stringResource(R.string.growth_point_challenge_stage, stageText(point, point.stageNumbers?.challenge)))
    RecordsMessage("당시 목표 ${goalText(point.goal)}")
    RecordsMessage("도전 목표 ${goalText(point.challengeGoal)}")
    val judgement = judgementTextRes(point.judgementState)?.let { stringResource(it) }
    val promotion =
        promotionTextRes(point.runKind, point.judgementState, point.promotionApplied)?.let { stringResource(it) }
    RecordsMessage(listOfNotNull(judgement, promotion).joinToString(" · "))
}

@Composable
internal fun GrowthTitle(text: String) {
    Text(text, style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary)
}

@Preview(name = "성장세 · 빈 기록")
@Composable
private fun EmptyGrowthPreview() {
    LearnRunTheme { GrowthScreen(GrowthState(GrowthView(null, null, emptyList(), emptyList(), emptyList(), emptyList())), {}, {}, {}) }
}

@Preview(name = "성장세 · 불러오는 중")
@Composable
private fun LoadingGrowthPreview() {
    LearnRunTheme { GrowthScreen(GrowthState(), {}, {}, {}) }
}

@Preview(name = "성장세 · 조회 실패")
@Composable
private fun FailedGrowthPreview() {
    LearnRunTheme { GrowthScreen(GrowthState(failed = true), {}, {}, {}) }
}

@Preview(name = "성장세 · 첫 측정 한 점")
@Composable
private fun SingleMeasurementPreview() {
    LearnRunTheme { GrowthScreen(GrowthState(previewDurationView()), {}, {}, {}) }
}

@Preview(name = "성장세 · 구성·도전 분리")
@Composable
private fun DurationConfigurationsPreview() {
    LearnRunTheme { GrowthScreen(GrowthState(previewDurationView(separated = true)), {}, {}, {}) }
}

@Preview(name = "성장세 · 측정 정보 부족")
@Composable
private fun MissingMeasurementPreview() {
    val view = previewDurationView()
    val series = view.series.single()
    val missing = series.copy(points = series.points.map { it.copy(value = null, valueState = GrowthValueState.MISSING_MEASUREMENT_INFO) })
    LearnRunTheme { GrowthScreen(GrowthState(view.copy(series = listOf(missing))), {}, {}, {}) }
}

@Preview(name = "성장세 · 고정 시간 안 거리")
@Composable
private fun FixedTimeDistancePreview() {
    val view = previewDurationView()
    val base =
        view.series
            .single()
            .points
            .single()
    val key = SeriesKey(Axis.DURATION, GrowthMetric.FIXED_TIME_DISTANCE, null, null, 1_800_000L)
    val points =
        listOf(
            base.copy(seriesKey = key, measurementId = null, value = 4_200.0, isFirstValid = false, isLatestValid = false),
            base.copy(seriesKey = key, measurementId = null, value = null, valueState = GrowthValueState.CALCULATING),
            base.copy(seriesKey = key, measurementId = null, value = null, valueState = GrowthValueState.INCOMPLETE),
        ).mapIndexed { index, point -> point.copy(at = point.at.plusSeconds(86_400L * index), isFirstValid = false, isLatestValid = false) }
    val fixed =
        view.copy(
            series = listOf(GrowthSeries(key, points, true)),
            fixedDurationMs = 1_800_000L,
            availableFixedDurationsMs = listOf(1_800_000L),
        )
    LearnRunTheme { GrowthScreen(GrowthState(fixed), {}, {}, {}) }
}

private fun previewDurationView(separated: Boolean = false): GrowthView {
    val key = SeriesKey(Axis.DURATION, GrowthMetric.ASSESSMENT_SUSTAINED, null, AssessmentConfiguration.COMFORTABLE)
    val id = Id(UUID.fromString("10000000-0000-4000-8000-000000000001"))
    val first =
        GrowthPoint(
            key,
            id,
            id,
            Instant.parse("2026-10-20T00:00:00Z"),
            600_000.0,
            GrowthValueState.VALUE,
            JudgementStatus.NOT_APPLICABLE,
            true,
            true,
            null,
            null,
            Goal(Axis.DURATION, durationMs = 1_200_000),
            null,
            false,
            null,
            localDate = LocalDate.of(2026, 10, 20),
            zoneId = ZoneId.of("Asia/Seoul"),
            runKind = RunKind.ASSESSMENT,
        )
    val series = listOf(GrowthSeries(key, listOf(first), true))
    val extra =
        if (separated) {
            val mixed = key.copy(configuration = AssessmentConfiguration.WALK_RUN)
            val moving = key.copy(metric = GrowthMetric.CHALLENGE_MOVING, configuration = null)
            listOf(
                GrowthSeries(mixed, listOf(first.copy(seriesKey = mixed)), true),
                GrowthSeries(
                    moving,
                    listOf(
                        first.copy(
                            seriesKey = moving,
                            value = 1_200_000.0,
                            measurementId = null,
                            isFirstValid = false,
                            isLatestValid = false,
                            judgementState = JudgementStatus.FAILED,
                        ),
                    ),
                    true,
                ),
            )
        } else {
            emptyList()
        }
    return GrowthView(Axis.DURATION, null, listOf(Axis.DURATION), emptyList(), series + extra, emptyList())
}
