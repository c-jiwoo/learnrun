package com.learnrun.feature.records.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.chart.ChartPoint
import com.learnrun.core.designsystem.chart.PaceFlowChart
import com.learnrun.core.designsystem.chart.PaceFlowChartModel
import com.learnrun.core.designsystem.component.LearnRunAiReportPanel
import com.learnrun.core.designsystem.component.LearnRunAiReportSections
import com.learnrun.core.designsystem.component.LearnRunAiSection
import com.learnrun.core.designsystem.component.LearnRunAiSectionTone
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunGoalProgress
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.component.LearnRunRoundIconButton
import com.learnrun.core.designsystem.component.LearnRunSoftIconTile
import com.learnrun.core.designsystem.component.LearnRunStatusPillTone
import com.learnrun.core.designsystem.component.LearnRunTag
import com.learnrun.core.designsystem.component.LearnRunTagTone
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.core.designsystem.component.LearnRunTimeSummary
import com.learnrun.core.designsystem.component.LearnRunTopBarDefaults
import com.learnrun.core.designsystem.component.LocalNavIslandInset
import com.learnrun.core.designsystem.component.diorama.Island
import com.learnrun.core.designsystem.component.floating
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.Split
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.model.run.WeightSource
import com.learnrun.core.domain.port.FeedbackEmptyReason
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.domain.records.FixedTimeDistanceState
import com.learnrun.core.domain.records.RecordDetail
import com.learnrun.core.domain.records.RecordXpReason
import com.learnrun.core.domain.records.TargetDistanceState
import com.learnrun.core.domain.report.judge.InRangeRatioCalculator
import com.learnrun.core.domain.report.judge.PaceJudgementChart
import com.learnrun.feature.records.R
import com.learnrun.feature.records.RecordStat
import com.learnrun.feature.records.RecordsCardTitle
import com.learnrun.feature.records.RecordsPaceTrack
import com.learnrun.feature.records.RecordsSignpost
import com.learnrun.feature.records.RecordsTrackMark
import com.learnrun.feature.records.assessmentText
import com.learnrun.feature.records.distanceText
import com.learnrun.feature.records.durationText
import com.learnrun.feature.records.fixedDurationText
import com.learnrun.feature.records.goalText
import com.learnrun.feature.records.journeyKindTextRes
import com.learnrun.feature.records.journeyStageText
import com.learnrun.feature.records.kindText
import com.learnrun.feature.records.list.RecordBadge
import com.learnrun.feature.records.list.RecordsMessage
import com.learnrun.feature.records.paceText
import com.learnrun.feature.records.promotionTextRes
import com.learnrun.feature.records.recordStartedAtText
import com.learnrun.feature.records.recordsSky
import com.learnrun.feature.records.recordsZone
import com.learnrun.feature.records.verdictTextRes
import com.learnrun.feature.records.verdictTone
import java.util.Locale
import kotlin.math.roundToInt
import com.learnrun.core.designsystem.R as DesignR

/**
 * 다른 spec이 채우는 상세 화면 자리(2026-11-06). feature 모듈은 서로를 모르니 app이 넘긴다. 비어 있으면 그 카드는 빠진다.
 * - [routeMap]: 009 경로 지도. "달린 경로" 카드 안에 그린다. 경로가 없을 때의 안내는 지도가 맡는다.
 *   상세가 이미 만든 판정 그래프([RecordDetail.paceChart])를 넘겨 지도가 같은 판정 기준으로 선 색을 칠한다.
 * - [fatigue]: 008 피로도 카드. 저장된 판정이 없는 기록이면 아무것도 그리지 않는다.
 * - [recordCard]: 009 오늘의 한 장 자동 카드 미리보기. [onShareCard]는 아래 "공유하기" 키로 카드 편집 화면을 연다.
 */
class RecordDetailSlots(
    val routeMap: (@Composable (runId: Id, paceChart: PaceJudgementChart?, modifier: Modifier) -> Unit)? = null,
    val fatigue: (@Composable (runId: Id) -> Unit)? = null,
    val recordCard: (@Composable () -> Unit)? = null,
    val onShareCard: (() -> Unit)? = null,
)

object RecordDetailTestTags {
    const val SCREEN = "record_detail"
    const val ROUTE = "record_route"
    const val FATIGUE = "record_fatigue"
    const val RECORD_CARD = "record_card"
    const val SHARE_CARD = "record_share_card"
}

@Composable
fun RecordDetailRoute(
    viewModel: RecordDetailViewModel,
    onBack: () -> Unit,
    onOpenGraph: (Id) -> Unit,
    onContinueAssessment: (Id) -> Unit,
    assessmentExertion: Int? = null,
    slots: RecordDetailSlots = RecordDetailSlots(),
) {
    DisposableEffect(viewModel) {
        viewModel.reload()
        onDispose { viewModel.stopObserving() }
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    RecordDetailScreen(
        state,
        onBack,
        onOpenGraph,
        onContinueAssessment,
        viewModel::savePerceivedExertion,
        viewModel::reload,
        assessmentExertion,
        slots = slots,
    )
}

/**
 * 기록 상세. 위에는 그 달리기 단계의 섬을 띄우고, 아래로 머리 카드(날짜·종류·판정), 지표, 달린 경로, 1km 구간, 판정 근거,
 * 페이스 흐름, 피로도, 체감 강도, AI 피드백, XP 적립 내역, 오늘의 한 장 카드를 쌓는다. 값은 모두 저장 당시 값이다.
 * 결과 화면(009)이 보이는 내용을 모두 담아, 지난 기록은 결과 화면을 다시 열지 않고 여기서 본다(2026-11-06).
 */
@Composable
fun RecordDetailScreen(
    state: RecordDetailState,
    onBack: () -> Unit,
    onOpenGraph: (Id) -> Unit,
    onContinueAssessment: (Id) -> Unit,
    onSavePerceivedExertion: (Int) -> Unit,
    onRetry: () -> Unit,
    assessmentExertion: Int? = null,
    modifier: Modifier = Modifier,
    slots: RecordDetailSlots = RecordDetailSlots(),
) {
    val detail = state.detail
    val stage = detail?.let(::titleStageNumber)
    val spacing = LearnRunTheme.spacing
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .recordsSky(recordsZone(stage), fromTop = true)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.screenHorizontal)
                // 하단 메뉴 아일랜드가 본문 위에 떠 있으므로 마지막 내용이 아일랜드에 가리지 않게 그 높이만큼 더 띄운다.
                .padding(bottom = spacing.xxl + LocalNavIslandInset.current)
                .testTag(RecordDetailTestTags.SCREEN),
        verticalArrangement = Arrangement.spacedBy(spacing.section),
    ) {
        DetailHero(stage, onBack)
        when {
            state.loading -> {
                LearnRunCard(Modifier.fillMaxWidth()) { RecordsMessage("기록을 불러오고 있어요") }
            }

            state.failed -> {
                LearnRunCard(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.md)) {
                    RecordsMessage("기록을 불러오지 못했어요")
                    LearnRunKeycapButton("다시 시도", onRetry, style = LearnRunKeycapStyle.SECONDARY)
                }
            }

            detail == null -> {
                LearnRunCard(Modifier.fillMaxWidth()) { RecordsMessage("기록을 찾을 수 없어요") }
            }

            else -> {
                DetailContent(detail, state.saving, onOpenGraph, onContinueAssessment, onSavePerceivedExertion, assessmentExertion, slots)
            }
        }
        state.message?.let {
            RecordsMessage(it)
            if (it.startsWith("열람 표시")) LearnRunTextButton("열람 표시 다시 시도", onRetry)
        }
        // 사진 촬영과 공유를 구분한다. 사진 없이도 자동 카드를 공유할 수 있다.
        if (detail != null && slots.onShareCard != null) {
            LearnRunKeycapButton(
                "공유하기",
                slots.onShareCard,
                Modifier.padding(top = spacing.sm).testTag(RecordDetailTestTags.SHARE_CARD),
                leadingIcon = DesignR.drawable.ic_lucide_send,
            )
        }
    }
}

/** 그 달리기 단계의 섬과 뒤로 키. 단계 정보가 없으면 첫 단계 섬을 쓴다. */
@Composable
private fun DetailHero(
    stage: Int?,
    onBack: () -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    Box(Modifier.fillMaxWidth().height(LearnRunTheme.sizes.recordHero)) {
        Island(
            stage = stage ?: 1,
            modifier =
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .padding(top = spacing.xxl * 3, bottom = spacing.sm)
                    .padding(horizontal = spacing.xxl * 2)
                    .floating(),
        )
        LearnRunRoundIconButton(
            DesignR.drawable.ic_lucide_chevron_left,
            "뒤로",
            onBack,
            // 다른 하위 화면 뒤로 키와 같은 높이(상태 표시줄 + pageTopPadding)에 둔다(S15P31E104-676).
            Modifier.windowInsetsPadding(LearnRunTopBarDefaults.pageTopInsets),
        )
    }
}

@Composable
private fun DetailContent(
    detail: RecordDetail,
    saving: Boolean,
    onOpenGraph: (Id) -> Unit,
    onContinueAssessment: (Id) -> Unit,
    onSavePerceivedExertion: (Int) -> Unit,
    assessmentExertion: Int?,
    slots: RecordDetailSlots,
) {
    val assessment = detail.assessment
    val report = detail.report
    val spacing = LearnRunTheme.spacing
    val start = detail.startConditions
    HeaderCard(detail)
    if (detail.heartRateSparse) {
        LearnRunTag(
            text = stringResource(DesignR.string.heart_rate_sparse),
            tone = LearnRunTagTone.WARNING,
        )
    }
    LearnRunCard(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.md)) {
        MetricRow(
            "거리" to distanceText(detail.distanceMeters),
            stringResource(DesignR.string.run_time_total) to durationText(detail.elapsedMs),
        )
        MetricRow("평균 페이스" to paceText(detail.averagePaceSecPerKm), "이동 시간" to durationText(detail.movingMs), accentFirst = true)
        MetricRow(
            "케이던스" to (detail.cadence?.avgSpm?.let { "${it.roundToInt()} SPM" } ?: "-"),
            "걸음 수" to (detail.stepCount?.let { "${it}걸음" } ?: "-"),
        )
        MetricRow("칼로리 추정" to (detail.calories.kcal?.let { String.format(Locale.KOREA, "%.1f kcal", it) } ?: "-"), null)
        LearnRunTimeSummary(
            null,
            detail.resultSummary
                ?.restMs
                ?.takeIf { it > 0 }
                ?.let(::durationText),
        )
        Text(
            if (detail.calories.weightSource == WeightSource.DEFAULT) "시작 당시 기본 체중 사용" else "시작 당시 프로필 체중 사용",
            style = LearnRunTheme.typography.caption,
            color = LearnRunTheme.colors.textSecondary,
        )
    }
    // 결과 화면의 경로 블록과 같은 지도다. 경로 점이 없으면 지도가 "경로 없음"을 보인다.
    slots.routeMap?.let { routeMap ->
        LearnRunCard(Modifier.fillMaxWidth().testTag(RecordDetailTestTags.ROUTE), verticalArrangement = Arrangement.spacedBy(spacing.md)) {
            RecordsCardTitle("달린 경로", trailing = distanceText(detail.distanceMeters))
            Box(
                Modifier.fillMaxWidth().clip(LearnRunTheme.shapes.inset),
            ) { routeMap(detail.runId, detail.paceChart, Modifier.fillMaxWidth()) }
        }
    }
    LearnRunCard(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.md)) {
        RecordsCardTitle("1km 구간별 페이스", trailing = start.targetPace?.let { "초록 띠가 목표 범위" })
        if (detail.splits.isEmpty()) RecordsMessage("-")
        SplitRows(detail.splits, start.targetPace?.fastSecPerKm, start.targetPace?.slowSecPerKm)
        LearnRunKeycapButton(
            "그래프 보기",
            { onOpenGraph(detail.runId) },
            Modifier.padding(top = spacing.xs).testTag("record_open_graph"),
            style = LearnRunKeycapStyle.SECONDARY,
            leadingIcon = DesignR.drawable.ic_lucide_activity,
        )
    }
    LearnRunCard(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        RecordsCardTitle("판정", Modifier.padding(bottom = spacing.xs))
        RecordsMessage(
            "목표 페이스를 지킨 시간 ${report?.inRangeTimeRatio?.let { "${InRangeRatioCalculator.displayPercent(it)}%" } ?: "-"}",
        )
        detail.verdict?.let { RecordsMessage(stringResource(R.string.record_verdict_line, stringResource(verdictTextRes(it)))) }
        // 결과 화면의 "후반 페이스" 줄과 같다. 비율은 기준을 넘었는데 깊이 가드로 실패한 기록이다(009 FR-003).
        if (report?.passed == false && detail.paceChart?.collapsed == true) {
            RecordsMessage("후반 페이스 · 후반에 목표보다 크게 느려졌어요")
        }
        promotionTextRes(detail.kind, detail.judgement.status, detail.judgement.promotionApplied)?.let {
            RecordsMessage(stringResource(it))
        }
        detail.targetDistance?.let { target ->
            val value =
                when (target) {
                    TargetDistanceState.Calculating -> "계산 중"
                    TargetDistanceState.Incomplete -> "미완주"
                    is TargetDistanceState.Measured -> durationText(target.movingMs)
                }
            RecordsMessage("목표 거리 실측 기록 $value")
        }
        detail.resultSummary?.goal?.let { goal ->
            LearnRunGoalProgress(
                goal.isDuration,
                if (goal.isDuration) durationText(goal.target.toLong()) else distanceText(goal.target),
                goal.actual?.let { if (goal.isDuration) durationText(it.toLong()) else distanceText(it) },
                goal.achieved,
            )
        }
        detail.fixedTimeDistance?.let { RecordsMessage(fixedTimeDistanceText(it, detail.goalSnapshot.goal?.durationMs)) }
        detail.resultSummary?.endReason?.let { reason ->
            RecordsMessage(stringResource(endReasonText(reason)))
        }
    }
    detail.paceChart?.let { chart ->
        LearnRunCard(Modifier.fillMaxWidth().testTag("record_pace_flow"), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
            RecordsCardTitle("페이스 흐름")
            PaceFlowChart(chart.toFlowModel())
        }
    }
    // 008 피로도. 저장된 판정이 있는 기록만 카드가 나온다.
    slots.fatigue?.let { fatigue -> Box(Modifier.fillMaxWidth().testTag(RecordDetailTestTags.FATIGUE)) { fatigue(detail.runId) } }
    when {
        detail.kind == RunKind.ASSESSMENT -> {
            if (assessment?.valid == true) {
                RecordsMessage("측정 체감 강도 ${assessmentExertion?.toString() ?: "정보 없음"}")
            }
            if (assessment?.valid == true && assessment.ladderChoice == null) {
                LearnRunKeycapButton("측정 결과에서 이어 하기", { onContinueAssessment(detail.runId) }, style = LearnRunKeycapStyle.SECONDARY)
            } else if (assessment == null) {
                LearnRunKeycapButton("측정 결과 확인", { onContinueAssessment(detail.runId) }, style = LearnRunKeycapStyle.SECONDARY)
            }
        }

        report != null -> {
            LearnRunCard(Modifier.fillMaxWidth()) { PerceivedExertionInput(report.perceivedExertion, saving, onSavePerceivedExertion) }
        }

        else -> {
            RecordsMessage("결과 계산 후 체감 강도를 고를 수 있어요")
        }
    }
    FeedbackContent(detail.feedback)
    XpCard(detail)
    // 009 오늘의 한 장. 결과 화면 맨 아래 블록과 같은 자동 카드 미리보기다.
    slots.recordCard?.let { card -> Box(Modifier.fillMaxWidth().testTag(RecordDetailTestTags.RECORD_CARD)) { card() } }
}

@Composable
private fun HeaderCard(detail: RecordDetail) {
    val start = detail.startConditions
    val spacing = LearnRunTheme.spacing
    val colors = LearnRunTheme.colors
    val stage = titleStageNumber(detail)
    LearnRunCard(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        Text(
            "${recordStartedAtText(detail.startedAt, start.zoneId)} · ${recordsZone(stage).name} 지형",
            style = LearnRunTheme.typography.caption,
            color = colors.textStrong,
        )
        Text(
            listOfNotNull(kindText(detail.kind), stage?.let { journeyStageText(start.journeyKind, it) }).joinToString(" · "),
            style = LearnRunTheme.typography.headline,
            color = colors.textPrimary,
            modifier = Modifier.semantics { heading() },
        )
        Row(Modifier.padding(vertical = spacing.xs), horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
            detail.verdict?.let { RecordBadge(stringResource(verdictTextRes(it)), verdictTone(it)) }
            if (detail.judgement.promotionApplied) RecordBadge("승급", LearnRunStatusPillTone.VIOLET)
            if (detail.notUploaded) RecordBadge(stringResource(R.string.record_not_uploaded), LearnRunStatusPillTone.ORANGE)
        }
        // 한 run의 현재·선택·도전 대상은 같은 여정 안 번호라 여정 종류는 줄 앞에 한 번만 붙인다.
        // 측정은 스테이지 번호가 둘 다 없으면 "정보 없음"만 두 번 나오므로 줄을 숨긴다. 다른 기록은 여정 종류라도 보이게 그대로 둔다.
        val stagesUnknown = start.currentStageNumber == null && start.selectedStageNumber == null
        if (!(detail.kind == RunKind.ASSESSMENT && stagesUnknown)) {
            val stages = "당시 현재 ${stageText(start.currentStageNumber)} · 선택 ${stageText(start.selectedStageNumber)}"
            DetailLine(
                start.journeyKind?.let { stringResource(R.string.record_journey_prefix, stringResource(journeyKindTextRes(it)), stages) }
                    ?: stages,
            )
        }
        start.challengeStageNumber?.let { DetailLine("도전 대상 ${journeyStageText(start.journeyKind, it)}") }
        DetailLine("시작 목표 ${goalText(detail.goalSnapshot.goal)}")
        start.challengeGoal?.let { DetailLine("도전 목표 ${goalText(it)}") }
        start.targetPace?.let { DetailLine("목표 페이스 ${paceText(it.fastSecPerKm)} ~ ${paceText(it.slowSecPerKm)}") }
        detail.assessment?.let(::assessmentText)?.let { DetailLine(it) }
    }
}

@Composable
private fun DetailLine(text: String) {
    Text(text, style = LearnRunTheme.typography.bodySmall, color = LearnRunTheme.colors.textSecondary)
}

// 목표 범위가 막대 가운데 1/3에 오도록 양옆에 범위 폭만큼 여유를 둔다.
private const val RANGE_THIRD = 1f / 3f

// 1km에 못 미치는 마지막 구간은 이정표에 실제 거리를 쓴다.
private const val FULL_SPLIT_METERS = 999.5

@Composable
private fun SplitRows(
    splits: List<Split>,
    fast: Double?,
    slow: Double?,
) {
    val paces = splits.mapNotNull { it.paceSecPerKm }
    val (low, high) =
        if (fast != null && slow != null && slow > fast) {
            val width = slow - fast
            fast - width to slow + width
        } else if (paces.isNotEmpty()) {
            val margin = ((paces.max() - paces.min()) / 2).coerceAtLeast(1.0)
            paces.min() - margin to paces.max() + margin
        } else {
            0.0 to 1.0
        }
    splits.forEach { split ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md),
            modifier = Modifier.semantics(mergeDescendants = true) {},
        ) {
            RecordsSignpost(
                if (split.distanceMeters < FULL_SPLIT_METERS) {
                    String.format(Locale.KOREA, "%.2fkm", split.distanceMeters / 1_000)
                } else {
                    "${split.index + 1}km"
                },
            )
            // 왼쪽이 느림, 오른쪽이 빠름(달리기 화면 페이스 게이지와 같은 방향).
            RecordsPaceTrack(
                fraction = split.paceSecPerKm?.let { ((high - it) / (high - low)).toFloat() } ?: 0f,
                modifier = Modifier.weight(1f),
                band = if (fast != null && slow != null) RANGE_THIRD..RANGE_THIRD * 2 else null,
                mark = RecordsTrackMark.DOT,
            )
            Text(paceText(split.paceSecPerKm), style = LearnRunTheme.typography.numberSmall, color = LearnRunTheme.colors.textPrimary)
        }
    }
}

@Composable
private fun FeedbackContent(feedback: FeedbackView) {
    if (feedback is FeedbackView.Empty && feedback.reason == FeedbackEmptyReason.HIDDEN) return
    val colors = LearnRunTheme.colors
    LearnRunCard(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md)) {
        RecordsCardTitle("AI 피드백")
        // 결과 화면 "코치 한마디"와 같은 AI 패널이다(018 T141). 완료인데 그릴 칸이 없으면 빈 패널 대신 "없어요" 줄을 둔다.
        val sections = (feedback as? FeedbackView.Ready)?.let { feedbackSections(it) }.orEmpty()
        if (sections.isNotEmpty()) {
            LearnRunAiReportPanel { LearnRunAiReportSections(sections) }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md), verticalAlignment = Alignment.CenterVertically) {
                LearnRunSoftIconTile(DesignR.drawable.ic_lucide_zap, colors.selectedSurface, colors.focusLip, colors.accentText)
                FeedbackText(
                    when (feedback) {
                        FeedbackView.Waiting -> "피드백을 기다리고 있어요"
                        FeedbackView.ConsentOff -> "AI 피드백 동의가 꺼져 있어요"
                        else -> "생성된 피드백이 없어요"
                    },
                )
            }
        }
    }
}

/**
 * 018 세 칸은 칸 이름 알약과 함께(잘한 점 초록·아쉬운 점 노랑·다음엔 파랑, "다음엔" 본문은 굵게), 018 전에 만든 문장형은 이름 없이 문장만 그린다
 * (018 FR-007·FR-008). 첫 측정 배치 요약이면 같은 세 칸을 "측정 결과 / 이렇게 정했어요 / 이렇게 달려요"로 읽고 이름 알약은 회색이다(018 FR-047).
 */
@Composable
private fun feedbackSections(feedback: FeedbackView.Ready): List<LearnRunAiSection> {
    val sections = feedback.sections ?: return feedback.sentences.map { LearnRunAiSection(label = null, text = it) }
    val labels = if (feedback.placement) PLACEMENT_SECTION_LABELS else REPORT_SECTION_LABELS
    // 이름·색 목록이 세 칸보다 짧으면 칸을 조용히 버리지 않고 바로 실패하게 인덱스로 꺼낸다.
    return listOf(sections.good, sections.shortfall, sections.next).mapIndexed { index, text ->
        val tone = if (feedback.placement) LearnRunAiSectionTone.NEUTRAL else REPORT_SECTION_TONES[index]
        LearnRunAiSection(stringResource(labels[index]), text, tone, emphasized = tone == LearnRunAiSectionTone.NEXT)
    }
}

private val REPORT_SECTION_TONES =
    listOf(LearnRunAiSectionTone.GOOD, LearnRunAiSectionTone.SHORTFALL, LearnRunAiSectionTone.NEXT)

private val REPORT_SECTION_LABELS =
    listOf(
        R.string.record_feedback_section_good,
        R.string.record_feedback_section_shortfall,
        R.string.record_feedback_section_next,
    )

private val PLACEMENT_SECTION_LABELS =
    listOf(
        R.string.record_feedback_section_measured,
        R.string.record_feedback_section_placement,
        R.string.record_feedback_section_stage1,
    )

@Composable
private fun FeedbackText(text: String) {
    Text(text, style = LearnRunTheme.typography.body, color = LearnRunTheme.colors.textStrong)
}

@Composable
private fun XpCard(detail: RecordDetail) {
    val colors = LearnRunTheme.colors
    LearnRunCard(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
        RecordsCardTitle(
            "XP 적립 내역",
            trailing = detail.xpEntries.takeIf { it.isNotEmpty() }?.let { "+${it.sumOf { entry -> entry.amount }} XP" },
            trailingColor = colors.accentText,
            trailingStrong = true,
        )
        if (detail.xpEntries.isEmpty()) RecordsMessage("적립 내역 정보 없음")
        detail.xpEntries.forEach {
            val reason =
                when (it.reason) {
                    RecordXpReason.MAINTENANCE_COMPLETE -> "기록 유지 완료"
                    RecordXpReason.CHALLENGE_COMPLETE -> "기록 도전 완료"
                    RecordXpReason.CHALLENGE_PASS_BONUS -> "승급 반영 통과 보너스"
                    RecordXpReason.ASSESSMENT_COMPLETE -> "측정 완료"
                }
            Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
                Text(reason, style = LearnRunTheme.typography.body, color = colors.textSecondary, modifier = Modifier.weight(1f))
                Text("+${it.amount} XP", style = LearnRunTheme.typography.numberSmall, color = colors.textPrimary)
            }
        }
    }
}

private fun stageText(stage: Int?): String = stage?.let { "스테이지 $it" } ?: "정보 없음"

/**
 * 늘리기 여정의 고정 시간 안 거리 줄. 009 결과 화면과 같은 "30분 안에 4.5km · 목표 4.6km" 형식이다.
 * 행이 없으면 총 거리·평균 페이스로 추정하지 않고 계산 중·고정 시간 미달만 보인다.
 */
@Composable
private fun fixedTimeDistanceText(
    state: FixedTimeDistanceState,
    goalDurationMs: Long?,
): String {
    val durationMs = (state as? FixedTimeDistanceState.Measured)?.fixedDurationMs ?: goalDurationMs
    val duration = fixedDurationText(durationMs)
    return when (state) {
        FixedTimeDistanceState.Calculating -> {
            stringResource(R.string.record_fixed_distance_calculating, duration)
        }

        FixedTimeDistanceState.Incomplete -> {
            stringResource(R.string.record_fixed_duration_not_reached, duration)
        }

        is FixedTimeDistanceState.Measured -> {
            val target = state.targetDistanceMeters
            if (target == null) {
                stringResource(R.string.record_fixed_distance_value_no_target, duration, kmOneDecimal(state.distanceMeters))
            } else {
                stringResource(R.string.record_fixed_distance_value, duration, kmOneDecimal(state.distanceMeters), kmOneDecimal(target))
            }
        }
    }
}

private fun kmOneDecimal(meters: Double): String = String.format(Locale.KOREA, "%.1f", meters / METERS_PER_KM)

private const val METERS_PER_KM = 1_000.0

@Composable
private fun MetricRow(
    first: Pair<String, String>,
    second: Pair<String, String>?,
    accentFirst: Boolean = false,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.lg)) {
        RecordStat(
            first.second,
            first.first,
            Modifier.weight(1f),
            valueStyle = LearnRunTheme.typography.numberTitle,
            valueColor = if (accentFirst) LearnRunTheme.colors.primaryText else LearnRunTheme.colors.textPrimary,
        )
        if (second != null) {
            RecordStat(second.second, second.first, Modifier.weight(1f), valueStyle = LearnRunTheme.typography.numberTitle)
        } else {
            Box(Modifier.weight(1f))
        }
    }
}

/** 판정 그래프 도메인 값 → designsystem [PaceFlowChartModel]. 결과 화면(009)과 같은 값을 그린다. */
private fun PaceJudgementChart.toFlowModel(): PaceFlowChartModel =
    PaceFlowChartModel(
        points = points.map { ChartPoint(it.minute, it.paceSecPerKm) },
        fastSecPerKm = fastSecPerKm,
        slowSecPerKm = slowSecPerKm,
        smoothingMinutes = smoothingMinutes,
    )

private fun endReasonText(reason: TrackingEndReason): Int =
    when (reason) {
        TrackingEndReason.USER -> DesignR.string.run_end_user
        TrackingEndReason.GOAL -> DesignR.string.run_end_goal
        TrackingEndReason.STOP -> DesignR.string.run_end_stop
        TrackingEndReason.PAUSE_TIMEOUT -> DesignR.string.run_end_pause
        TrackingEndReason.APP_EXIT -> DesignR.string.run_end_app_exit
        TrackingEndReason.PERMISSION_REVOKED, TrackingEndReason.LOCATION_OFF -> DesignR.string.run_end_location
        TrackingEndReason.SAFETY_LIMIT -> DesignR.string.run_end_safety
        TrackingEndReason.START_FAILED -> DesignR.string.run_end_start_failed
    }

/**
 * 제목·지형에 쓰는 스테이지. 기록 도전은 선택 스테이지에 당시 현재 스테이지가 들어 있어(004 SelectionPolicy) 도전 대상 스테이지를 쓴다.
 * 결과 화면과 같은 번호다(S15P31E104-595, QA 5차 F65). "당시 현재 · 선택 · 도전 대상" 줄은 저장값 그대로 보인다.
 */
internal fun titleStageNumber(detail: RecordDetail): Int? {
    val start = detail.startConditions
    return start.challengeStageNumber?.takeIf { detail.kind == RunKind.CHALLENGE } ?: start.selectedStageNumber ?: start.currentStageNumber
}
