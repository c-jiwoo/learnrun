package com.learnrun.app.debug

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.learnrun.app.R
import com.learnrun.core.designsystem.chart.rememberChartCursorState
import com.learnrun.core.designsystem.component.RunMap
import com.learnrun.core.designsystem.component.RunMapDefaults
import com.learnrun.core.designsystem.component.RunMapDot
import com.learnrun.core.designsystem.route.RouteMapData
import com.learnrun.core.designsystem.route.RouteSample
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.ImprovementKind
import com.learnrun.core.domain.model.run.RecommendationKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.report.card.CardContent
import com.learnrun.core.domain.report.chart.Band
import com.learnrun.core.domain.report.chart.BandKind
import com.learnrun.core.domain.report.chart.ChartData
import com.learnrun.core.domain.report.chart.ChartPoint
import com.learnrun.core.domain.report.chart.Metric
import com.learnrun.core.domain.report.chart.Series
import com.learnrun.core.domain.report.chart.TimeRange
import com.learnrun.core.domain.report.chart.ValueRange
import com.learnrun.core.domain.report.coaching.ReportPhrases
import com.learnrun.core.domain.report.slot.AiFeedbackSlot
import com.learnrun.core.domain.report.slot.AiFeedbackState
import com.learnrun.core.domain.report.slot.ResultSlot
import com.learnrun.core.domain.report.slot.XpBadge
import com.learnrun.core.fixtures.interval.IntervalSamples
import com.learnrun.feature.interval.result.IntervalResultSection
import com.learnrun.feature.report.FinalizeStatus
import com.learnrun.feature.report.ImprovementLine
import com.learnrun.feature.report.RecommendationLine
import com.learnrun.feature.report.RecordLine
import com.learnrun.feature.report.ResultHeader
import com.learnrun.feature.report.ResultHero
import com.learnrun.feature.report.ResultScreen
import com.learnrun.feature.report.ResultScreenSlots
import com.learnrun.feature.report.ResultSummary
import com.learnrun.feature.report.ResultUiState
import com.learnrun.feature.report.ResultUiStateFactory
import com.learnrun.feature.report.SplitEvenness
import com.learnrun.feature.report.SplitEvennessLine
import com.learnrun.feature.report.Verdict
import com.learnrun.feature.report.card.RecordCardScreen
import com.learnrun.feature.report.card.RecordCardUiState
import com.learnrun.feature.report.charts.MetricDetailScreen
import com.learnrun.feature.report.charts.MetricDetailUiState
import com.learnrun.feature.report.navigation.ReportEntry
import com.learnrun.prototype.PrototypeGroup
import com.learnrun.prototype.PrototypeScreen
import java.time.Duration
import java.time.Instant
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

// 009·010 결과. Figma 상태(233~239)는 시안에 보이는 숫자를 그대로 둔다: 기록 도전 6단계 22분, 목표 페이스 7'35"~8'05".
// 경로 지도는 Robolectric에서 카카오맵을 그릴 수 없어 디자인 확인용 가상 강변 지도(RunMap)로 대신한다.

internal fun reportGroup() =
    PrototypeGroup(
        title = R.string.debug_screens_group_report,
        screens =
            listOf(
                PrototypeScreen(
                    title = R.string.debug_screens_result,
                    figmaNodes = listOf("233:2", "234:2", "235:2", "236:2", "237:2"),
                    states =
                        listOf(
                            result("통과·승급 (233:2)", passed),
                            result("기록 유지 통과 (234:2)", kept),
                            result("미통과·목표 미달 (235:2)", failed),
                            result("판정 중 (236:2)", pending),
                            result("인터벌 (237:2)", interval(), interval = true),
                        ),
                ),
                PrototypeScreen(
                    title = R.string.debug_screens_metrics,
                    figmaNodes = listOf("238:2"),
                    states =
                        listOf(
                            screenState("지표 그래프 (238:2)") { modifier -> Metrics(modifier) },
                            screenState("고도 수준 곡선·끊김·정지") { modifier -> Metrics(modifier, interruptedChartData, 237.0) },
                            screenState("45분·시간 이동·끊김·정지") { modifier -> Metrics(modifier, longChartData) },
                        ),
                ),
                PrototypeScreen(
                    title = R.string.debug_screens_record_card,
                    figmaNodes = listOf("239:2"),
                    states = listOf(screenState("인증하기 (239:2)") { modifier -> RecordCard(modifier) }),
                ),
            ),
    )

private fun result(
    name: String,
    state: ResultUiState.Ready,
    interval: Boolean = false,
) = screenState(name) { modifier ->
    var current by remember { mutableStateOf(state) }
    ResultScreen(
        state = current,
        onKeep = {},
        onDiscard = {},
        onClose = {},
        onOpenAssessment = {},
        onPerceivedExertion = { current = current.copy(perceivedExertion = it) },
        onAcknowledgeRecommendation = {
            current = current.copy(recommendation = current.recommendation?.copy(acknowledged = true))
        },
        slots =
            ResultScreenSlots(
                intervalSection = { model ->
                    if (interval) IntervalResultSection(model.intervals, model.summary)
                },
                onOpenDetails = if (state.header.verdict == Verdict.PENDING) null else ({}),
                routeMap = { _, mapModifier -> DemoRouteMap(mapModifier) },
                onShareCard = {},
            ),
        modifier = modifier,
    )
}

@Composable
private fun DemoRouteMap(modifier: Modifier) {
    RunMap(
        meters = DEMO_METERS,
        dot = RunMapDot.NONE,
        contentDescription = "",
        modifier = modifier.fillMaxWidth().height(LearnRunTheme.sizes.routeMapHeight),
        fade = false,
        padTop = RunMapDefaults.CardPadding,
        padBottom = RunMapDefaults.CardPadding,
        fit = true,
        showHeading = false,
    )
}

private const val DEMO_METERS = 2_880

private val demoPace = PaceRange(fastSecPerKm = 455.0, slowSecPerKm = 485.0)

private val demoRoute: RouteMapData =
    RouteMapData.from((0..60).map { RouteSample(37.52 + it * 0.0001, 126.93 + it * 0.0003, it * 20_000L) })

private fun ready(
    verdict: Verdict,
    ratio: Int?,
    hero: ResultHero,
    summary: ResultSummary,
    improvement: ImprovementLine?,
    recommendation: RecommendationLine?,
    ai: AiFeedbackSlot,
    xp: Int?,
    exertion: Int?,
    record: RecordLine? = null,
    evenness: SplitEvennessLine? = null,
) = ResultUiState.Ready(
    runId = "demo",
    entry = ReportEntry.FINISH,
    header =
        ResultHeader(
            verdict = verdict,
            isInterval = false,
            ratioPercent = ratio,
            intervalAchievementPercent = null,
            thresholdPercent = 70,
            splitEvenness = evenness,
            record = record,
            durationGoalAchieved = null,
            shortRun = null,
        ),
    route = demoRoute,
    summary = summary,
    slots = mapOf(ResultSlot.AI_FEEDBACK to ai, ResultSlot.XP to xp?.let(::XpBadge)),
    improvement = improvement ?: ImprovementLine(ImprovementKind.NONE, ReportPhrases.FIX_NONE, ReportPhrases.text(ReportPhrases.FIX_NONE)),
    recommendation = recommendation,
    perceivedExertion = exertion,
    asksPerceivedExertion = true,
    finalize = if (verdict == Verdict.PENDING) FinalizeStatus.RUNNING else FinalizeStatus.DONE,
    hero = hero,
)

private val fullSummary =
    ResultSummary(
        distanceMeters = 2_880.0,
        movingMs = 1_350_000,
        averagePaceSecPerKm = 468.0,
        cadenceSpm = 166,
        stepCount = 3_740,
        caloriesKcal = 216,
    )

private fun ai(text: String) = AiFeedbackSlot(AiFeedbackState.READY, listOf(text), null)

private val passed =
    ready(
        verdict = Verdict.PASSED,
        ratio = 75,
        hero = ResultHero(RunKind.CHALLENGE, stage = 6, goalMinutes = 22, targetPace = demoPace),
        summary = fullSummary,
        improvement = ImprovementLine(ImprovementKind.SLOW, ReportPhrases.FIX_SLOW, ReportPhrases.text(ReportPhrases.FIX_SLOW)),
        recommendation = RecommendationLine(RecommendationKind.MAINTENANCE, ReportPhrases.RECOMMEND_MAINTENANCE, acknowledged = true),
        ai = ai("마지막 5분이 조금 느려졌지만 끝까지 잘 버텼어요."),
        xp = 20,
        exertion = 3,
        evenness = SplitEvennessLine(6, SplitEvenness.EVEN),
    )

private val kept =
    ready(
        verdict = Verdict.PASSED,
        ratio = 73,
        hero = ResultHero(RunKind.MAINTENANCE, stage = 5, goalMinutes = 20, targetPace = demoPace),
        summary = fullSummary.copy(distanceMeters = 2_660.0, movingMs = 1_250_000, averagePaceSecPerKm = 470.0),
        improvement = null,
        recommendation = RecommendationLine(RecommendationKind.MAINTENANCE, ReportPhrases.RECOMMEND_MAINTENANCE, acknowledged = true),
        ai = ai("처음부터 끝까지 범위 안에서 고르게 달렸어요."),
        xp = 10,
        exertion = 2,
        evenness = SplitEvennessLine(5, SplitEvenness.EVEN),
    )

private val failed =
    ready(
        verdict = Verdict.FAILED,
        ratio = 62,
        hero = ResultHero(RunKind.CHALLENGE, stage = 6, goalMinutes = 22, targetPace = demoPace),
        summary = fullSummary.copy(distanceMeters = 2_310.0, movingMs = 1_090_000, averagePaceSecPerKm = 472.0),
        improvement = ImprovementLine(ImprovementKind.FAST, ReportPhrases.FIX_FAST, ReportPhrases.text(ReportPhrases.FIX_FAST)),
        recommendation = RecommendationLine(RecommendationKind.MAINTENANCE, ReportPhrases.RECOMMEND_MAINTENANCE, acknowledged = true),
        ai = AiFeedbackSlot.HIDDEN,
        xp = null,
        exertion = 4,
        evenness = SplitEvennessLine(14, SplitEvenness.UNEVEN),
    )

private val pending =
    ready(
        verdict = Verdict.PENDING,
        ratio = null,
        hero = ResultHero(RunKind.CHALLENGE, stage = 6, goalMinutes = 22, targetPace = demoPace),
        summary = fullSummary,
        improvement = null,
        recommendation = null,
        ai = AiFeedbackSlot(AiFeedbackState.WAITING, emptyList(), null),
        xp = null,
        exertion = null,
        record = RecordLine.Calculating,
    )

// 인터벌은 007 표본 기록을 결과 상태로 그대로 바꾼다.
private fun interval(): ResultUiState.Ready {
    val state =
        ResultUiStateFactory.create(
            record = IntervalSamples.completed(),
            detail = null,
            held = false,
            entry = ReportEntry.FINISH,
            answer = null,
            fatigue = null,
            aiFeedback = AiFeedbackSlot.HIDDEN,
            xp = XpBadge(10),
        ) as ResultUiState.Ready
    // 표본 기록에는 report가 없어 판정 중으로 나오므로, 판정이 끝난 모습으로 바꿔 둔다.
    return state.copy(
        header = state.header.copy(verdict = Verdict.PASSED),
        route = demoRoute,
        // 표본 기록에는 동작 센서 값이 없어 시안 숫자로 채운다.
        summary = state.summary.copy(cadenceSpm = 168, stepCount = 4_120, caloriesKcal = 248),
        perceivedExertion = 4,
        asksPerceivedExertion = true,
        hero = state.hero?.copy(stage = 5, goalMinutes = 26),
    )
}

// 22분 30초 기록 도전의 지표 그래프. 페이스는 15분 근처에서 느려지고 케이던스는 12~15분에 떨어진다.
private val chartStart: Instant = Instant.parse("2026-10-21T06:00:00Z")
private const val CHART_MINUTES = 22.5

private fun chartSeries(
    metric: Metric,
    value: (Double) -> Double,
): Series {
    val points =
        (0..(CHART_MINUTES * 4).toInt())
            .map { step ->
                step / 4.0
            }.map { ChartPoint(chartStart.plusSeconds((it * 60).toLong()), value(it)) }
    return Series(metric, points, points, emptyList())
}

private val chartData: ChartData by lazy {
    val end = chartStart.plus(Duration.ofSeconds((CHART_MINUTES * 60).toLong()))
    ChartData(
        series =
            mapOf(
                Metric.PACE to
                    chartSeries(Metric.PACE) { 470 + 18 * sin(it / 2.2) + if (it in 12.0..15.0) 30 * sin((it - 12) / 3 * PI) else 0.0 },
                Metric.GAP to chartSeries(Metric.GAP) { 470 + 4 * sin(it / 3.0) },
                Metric.CADENCE to
                    chartSeries(Metric.CADENCE) { 168 + 8 * sin(it / 2.5) - if (it in 12.0..15.0) 14 * sin((it - 12) / 3 * PI) else 0.0 },
                Metric.ELEVATION to chartSeries(Metric.ELEVATION) { 12 + 10 * sin((it / CHART_MINUTES) * PI) },
                Metric.HEART_RATE to chartSeries(Metric.HEART_RATE) { 140 + 12 * sin(it / 3.0) },
            ),
        bands =
            listOf(
                Band(BandKind.TARGET_RANGE, chartStart, end, ValueRange(455.0, 485.0)),
                Band(BandKind.AFTER_FATIGUE, chartStart.plusSeconds(12 * 60), chartStart.plusSeconds(15 * 60)),
            ),
        timeAxis = TimeRange(chartStart, end),
    )
}

// 신호 공백과 정지를 같은 화면에서 비교하는 debug 전용 표본. 저장된 기록은 바꾸지 않는다.
private val interruptedChartData: ChartData by lazy {
    val end = chartStart.plusSeconds(600)
    val missing = TimeRange(chartStart.plusSeconds(230), chartStart.plusSeconds(243))
    chartData.copy(
        series =
            Metric.entries.associateWith { metric ->
                val gaps = if (metric == Metric.PACE || metric == Metric.GAP) listOf(missing) else emptyList()
                // 1초 간격은 유지하되 고도와 비슷한 주기의 굴곡과 둥근 가속·감속을 넣는다.
                val points =
                    (0 until 600)
                        .map { second ->
                            ChartPoint(chartStart.plusSeconds(second.toLong()), realtimeMetricValue(metric, second.toDouble()))
                        }.filter { point -> gaps.none { point.at > it.start && point.at < it.end } }
                Series(metric, points, points, gaps)
            },
        bands =
            listOf(
                Band(BandKind.TARGET_RANGE, chartStart, end, ValueRange(455.0, 485.0)),
                Band(BandKind.PAUSE, chartStart.plusSeconds(360), chartStart.plusSeconds(390)),
            ),
        timeAxis = TimeRange(chartStart, end),
    )
}

// 긴 기록의 실제 화면 조작을 확인하는 debug 표본. 실제 기록과 같은 MetricDetailScreen을 쓴다.
private val longChartData: ChartData by lazy {
    val end = chartStart.plusSeconds(2700)
    val missing = (0..4).map { TimeRange(chartStart.plusSeconds(it * 600L + 230), chartStart.plusSeconds(it * 600L + 243)) }
    interruptedChartData.copy(
        series =
            Metric.entries.associateWith { metric ->
                val gaps = if (metric in listOf(Metric.PACE, Metric.GAP, Metric.CADENCE)) missing else emptyList()
                val points =
                    (0..2700)
                        .map { second ->
                            ChartPoint(chartStart.plusSeconds(second.toLong()), realtimeMetricValue(metric, (second % 600).toDouble()))
                        }.filter { point -> gaps.none { point.at > it.start && point.at < it.end } }
                Series(metric, points, points, gaps)
            },
        bands = (0..3).map { Band(BandKind.PAUSE, chartStart.plusSeconds(it * 600L + 360), chartStart.plusSeconds(it * 600L + 390)) },
        timeAxis = TimeRange(chartStart, end),
    )
}

private fun realtimeMetricValue(
    metric: Metric,
    second: Double,
): Double {
    fun pulse(
        center: Double,
        width: Double,
        amount: Double,
    ): Double {
        val distance = abs(second - center)
        return if (distance >= width) 0.0 else amount * (1 + cos(PI * distance / width)) / 2
    }
    val trend = 9 * sin(second / 70)
    val variation = 3 * sin(second / 17) + 1.2 * sin(second / 8)
    val changes =
        pulse(76.0, 35.0, -14.0) + pulse(145.0, 40.0, 18.0) +
            pulse(285.0, 35.0, -12.0) + pulse(470.0, 40.0, 16.0)
    return when (metric) {
        Metric.PACE -> 470 + trend + variation + changes
        Metric.GAP -> 464 + trend * 0.7 + variation * 0.75 + changes * 0.8
        Metric.CADENCE -> 168 - (trend + changes) * 0.13 + 0.6 * sin(second / 17) + 0.25 * sin(second / 8)
        Metric.ELEVATION -> 12 + 3 * sin(second / 65) + sin(second / 17)
        Metric.HEART_RATE -> 145 + second / 60 + 1.5 * sin(second / 70) + 0.3 * sin(second / 17)
    }
}

@Composable
private fun Metrics(
    modifier: Modifier,
    data: ChartData = chartData,
    initialSeconds: Double = 14.0 * 60,
) {
    // 14분 지점을 누른 채로 둔다.
    val cursor = rememberChartCursorState(initial = initialSeconds)
    MetricDetailScreen(
        state =
            MetricDetailUiState.Ready(
                data,
                heartRateRecorded = true,
                sourceLabel =
                    when {
                        data === longChartData -> "45분 가상 러닝 · 시간 이동·측정 끊김·일시정지 확인용"
                        data === interruptedChartData -> "가상 러닝 데이터 · 1초 간격 · 고도 수준의 둥근 변화"
                        else -> null
                    },
            ),
        onBack = {},
        cursor = cursor,
        modifier = modifier,
    )
}

@Composable
private fun RecordCard(modifier: Modifier) {
    var state by remember {
        mutableStateOf(
            RecordCardUiState(
                photoUri = "demo",
                content = CardContent(stageNumber = 6, elapsedMs = 1_350_000, inRangeRatioPercent = 75, comparisonText = null),
                comparison = null,
                comparisonOn = false,
            ),
        )
    }
    // 사진 없이 섬 장면 배경으로 둔다.
    RecordCardScreen(
        state = state,
        photo = null,
        onToggleComparison = { state = state.copy(comparisonOn = !state.comparisonOn) },
        onShare = {},
        onBack = {},
        onShareFailed = {},
        modifier = modifier,
    )
}
