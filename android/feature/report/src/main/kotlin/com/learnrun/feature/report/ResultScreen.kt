package com.learnrun.feature.report

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunPrimaryButton
import com.learnrun.core.designsystem.component.LearnRunSecondaryButton
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.route.RouteMapData
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.report.coaching.ReportPhrases
import com.learnrun.core.domain.report.slot.AiFeedbackState
import com.learnrun.core.domain.report.slot.IntervalSectionModel
import com.learnrun.feature.report.card.RecordCardScreen
import com.learnrun.feature.report.card.RecordCardSection
import com.learnrun.feature.report.card.RecordCardViewModel
import com.learnrun.feature.report.card.rememberRecordCardController
import com.learnrun.feature.report.route.RouteMap
import com.learnrun.feature.report.sections.AiFeedbackSlotSection
import com.learnrun.feature.report.sections.FatigueSlotSection
import com.learnrun.feature.report.sections.IntervalSlotSection
import com.learnrun.feature.report.sections.LabelValueRow
import com.learnrun.feature.report.sections.SectionBody
import com.learnrun.feature.report.sections.SectionTitle
import com.learnrun.feature.report.sections.XpBadgeLabel
import java.util.Locale

/** 결과 화면 블록. 순서는 spec FR-008·contracts/screen-slots.md 그대로다. XP 자리는 판정 줄 안에 있다. */
enum class ResultBlock {
    HEADER,
    ROUTE,
    SUMMARY,
    INTERVAL,
    FATIGUE,
    IMPROVEMENT,
    RECOMMENDATION,
    AI_FEEDBACK,
    PERCEIVED_EXERTION,

    // 비교 대상 축하·오늘의 한 장·자세히 보기
    FOOTER,
}

object ResultTestTags {
    const val SCREEN = "report_result_screen"
    const val VERDICT = "report_verdict"
    const val SHORT_KEEP = "report_short_keep"
    const val SHORT_DISCARD = "report_short_discard"
    const val CLOSE = "report_close"
    const val DETAILS = "report_details"
    const val CELEBRATION = "report_celebration"
    const val RECOMMENDATION_ACKNOWLEDGE = "report_recommendation_acknowledge"

    fun block(block: ResultBlock): String = "report_block_${block.name}"
}

/**
 * 다른 스펙·다른 스토리가 채우는 화면 자리. 비어 있으면 그 블록은 빠지고 나머지 순서는 그대로다(FR-013).
 * - [intervalSection]: 007 `IntervalResultSection`. 앱이 넘기고, 없으면 009 기본 렌더러.
 * - [recordCard]: US5 오늘의 한 장. [ResultRoute]가 `RecordCardViewModel`을 받으면 자동 카드와 "오늘의 한 장" 버튼으로 채운다.
 * - [onOpenDetails]: US4 지표 그래프("자세히 보기", FR-012).
 * - [routeMap]: 경로 블록. 기본은 [RouteMap](카카오맵 또는 RouteCanvas).
 * 비교 대상 축하(T046)는 자리가 아니라 상태([ResultUiState.Ready.celebration])로 받아 [CelebrationBanner]로 그린다.
 * 체감 강도(T052)도 상태([ResultUiState.Ready.asksPerceivedExertion])로 정해 [PerceivedExertionPicker]로 그린다.
 */
class ResultScreenSlots(
    val intervalSection: @Composable (IntervalSectionModel) -> Unit = { IntervalSlotSection(it) },
    val recordCard: (@Composable () -> Unit)? = null,
    val onOpenDetails: (() -> Unit)? = null,
    val routeMap: @Composable (route: RouteMapData, modifier: Modifier) -> Unit = { route, modifier -> RouteMap(route, modifier) },
    // feature 간 의존 없이 app이 010 안내와 001 설정 이동을 연결한다.
    val aiFeedbackConsentNotice: (@Composable () -> Unit)? = null,
)

/**
 * 결과 화면 진입점(T045). [onClose]는 화면을 닫는 동작으로, 들어온 경로에 따라 app 내비게이션이 정한다(FR-037, T047).
 * 측정 기록이면 [onOpenAssessment]로 003 결과 흐름에 넘긴다.
 */
@Composable
fun ResultRoute(
    viewModel: ResultViewModel,
    onClose: () -> Unit,
    onOpenAssessment: (runId: String) -> Unit,
    modifier: Modifier = Modifier,
    slots: ResultScreenSlots = ResultScreenSlots(),
    recordCard: RecordCardViewModel? = null,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val currentOnClose by rememberUpdatedState(onClose)
    val context = LocalContext.current
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                ResultEvent.Close -> {
                    currentOnClose()
                }

                ResultEvent.PerceivedExertionNotSaved -> {
                    Toast.makeText(context, R.string.report_exertion_save_failed, Toast.LENGTH_SHORT).show()
                }

                ResultEvent.AiReactionNotSaved -> {
                    Toast.makeText(context, R.string.report_ai_reaction_save_failed, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    // 오늘의 한 장(US5). 사진을 고르면 카드 화면을 결과 화면 대신 그리고, 뒤로 가면 결과 화면으로 돌아온다.
    val card = recordCard?.let { rememberRecordCardController(it) }
    if (recordCard != null && card != null && card.state.editing) {
        RecordCardScreen(
            state = card.state,
            photo = card.photo,
            onToggleComparison = recordCard::toggleComparison,
            onShare = recordCard::share,
            onBack = recordCard::closeEditor,
            onShareFailed = recordCard::onShareFailed,
            modifier = modifier,
        )
        return
    }
    val cardContent = (state as? ResultUiState.Ready)?.card
    val screenSlots =
        if (card == null || cardContent == null) {
            slots
        } else {
            ResultScreenSlots(
                intervalSection = slots.intervalSection,
                recordCard = {
                    RecordCardSection(
                        content = cardContent,
                        message = card.state.message,
                        onPick = card.pick,
                        onAutoCardRendered = viewModel::onAutoCardRendered,
                    )
                },
                onOpenDetails = slots.onOpenDetails,
                routeMap = slots.routeMap,
                aiFeedbackConsentNotice = slots.aiFeedbackConsentNotice,
            )
        }
    ResultScreen(
        state = state,
        onKeep = viewModel::keep,
        onDiscard = viewModel::discard,
        onClose = onClose,
        onOpenAssessment = onOpenAssessment,
        onCelebrationShown = viewModel::onCelebrationShown,
        onAcknowledgeRecommendation = viewModel::acknowledgeRecommendation,
        onPerceivedExertion = viewModel::selectPerceivedExertion,
        onAiFeedbackHelpful = viewModel::markAiFeedbackHelpful,
        modifier = modifier,
        slots = screenSlots,
    )
}

@Composable
fun ResultScreen(
    state: ResultUiState,
    onKeep: () -> Unit,
    onDiscard: () -> Unit,
    onClose: () -> Unit,
    onOpenAssessment: (runId: String) -> Unit,
    modifier: Modifier = Modifier,
    onCelebrationShown: () -> Unit = {},
    onAcknowledgeRecommendation: () -> Unit = {},
    onPerceivedExertion: (Int) -> Unit = {},
    onAiFeedbackHelpful: () -> Unit = {},
    slots: ResultScreenSlots = ResultScreenSlots(),
) {
    val screenModifier =
        modifier
            .fillMaxSize()
            .background(LearnRunTheme.colors.screen)
            .testTag(ResultTestTags.SCREEN)
    when (state) {
        ResultUiState.Loading -> {
            Box(modifier = screenModifier)
        }

        ResultUiState.Missing -> {
            Column(
                modifier = screenModifier.systemBarsPadding().padding(LearnRunTheme.spacing.screenHorizontal),
                verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.lg),
            ) {
                SectionBody(stringResource(R.string.report_result_missing))
                LearnRunPrimaryButton(
                    text = stringResource(R.string.report_close),
                    onClick = onClose,
                    modifier = Modifier.testTag(ResultTestTags.CLOSE),
                )
            }
        }

        // 측정은 003이 유효·무효, 체감 강도, 사다리 선택을 맡는다. 무효면 003이 이유와 "다시 재기"만 보인다.
        is ResultUiState.Assessment -> {
            val open by rememberUpdatedState(onOpenAssessment)
            LaunchedEffect(state.runId) { open(state.runId) }
            Box(modifier = screenModifier)
        }

        is ResultUiState.Ready -> {
            ReadyContent(
                state = state,
                onKeep = onKeep,
                onDiscard = onDiscard,
                onClose = onClose,
                onCelebrationShown = onCelebrationShown,
                onAcknowledgeRecommendation = onAcknowledgeRecommendation,
                onPerceivedExertion = onPerceivedExertion,
                onAiFeedbackHelpful = onAiFeedbackHelpful,
                slots = slots,
                modifier = screenModifier,
            )
        }
    }
}

@Composable
private fun ReadyContent(
    state: ResultUiState.Ready,
    onKeep: () -> Unit,
    onDiscard: () -> Unit,
    onClose: () -> Unit,
    onCelebrationShown: () -> Unit,
    onAcknowledgeRecommendation: () -> Unit,
    onPerceivedExertion: (Int) -> Unit,
    onAiFeedbackHelpful: () -> Unit,
    slots: ResultScreenSlots,
    modifier: Modifier,
) {
    val spacing = LearnRunTheme.spacing
    Column(
        modifier =
            modifier
                .verticalScroll(rememberScrollState())
                .systemBarsPadding()
                .padding(horizontal = spacing.screenHorizontal, vertical = spacing.lg),
        verticalArrangement = Arrangement.spacedBy(spacing.section),
    ) {
        Text(
            text = stringResource(R.string.report_result_title),
            style = LearnRunTheme.typography.headline,
            color = LearnRunTheme.colors.textPrimary,
        )
        Block(ResultBlock.HEADER) { HeaderBlock(state, onKeep, onDiscard) }
        Block(ResultBlock.ROUTE) {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                SectionTitle(stringResource(R.string.report_route_title))
                slots.routeMap(state.route, Modifier.fillMaxWidth())
            }
        }
        Block(ResultBlock.SUMMARY) { SummaryBlock(state.summary) }
        state.interval?.let { model -> Block(ResultBlock.INTERVAL) { slots.intervalSection(model) } }
        state.fatigue?.let { model -> Block(ResultBlock.FATIGUE) { FatigueSlotSection(model) } }
        Block(ResultBlock.IMPROVEMENT) { ImprovementBlock(state.improvement) }
        state.recommendation?.let { line ->
            Block(ResultBlock.RECOMMENDATION) { RecommendationBlock(line, onAcknowledgeRecommendation) }
        }
        if (state.aiFeedback?.state == AiFeedbackState.CONSENT_OFF) {
            slots.aiFeedbackConsentNotice?.let { notice -> Block(ResultBlock.AI_FEEDBACK) { notice() } }
        } else if (state.aiFeedback?.state == AiFeedbackState.WAITING || state.aiFeedback?.state == AiFeedbackState.READY) {
            Block(ResultBlock.AI_FEEDBACK) { AiFeedbackSlotSection(state.aiFeedback, onHelpful = onAiFeedbackHelpful) }
        }
        // 고를 때마다 저장한다. 고르지 않고 닫으면 비어 있고 011 상세에서 나중에 고른다(FR-015).
        if (state.asksPerceivedExertion) {
            Block(ResultBlock.PERCEIVED_EXERTION) { PerceivedExertionPicker(state.perceivedExertion, onPerceivedExertion) }
        }
        val celebration = state.celebration
        if (celebration != null || slots.recordCard != null || slots.onOpenDetails != null) {
            Block(ResultBlock.FOOTER) {
                Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    celebration?.let { CelebrationBanner(it, onCelebrationShown) }
                    slots.recordCard?.invoke()
                    slots.onOpenDetails?.let { open ->
                        LearnRunTextButton(
                            text = stringResource(R.string.report_details),
                            onClick = open,
                            modifier = Modifier.testTag(ResultTestTags.DETAILS),
                        )
                    }
                }
            }
        }
        LearnRunPrimaryButton(
            text = stringResource(R.string.report_close),
            onClick = onClose,
            modifier = Modifier.testTag(ResultTestTags.CLOSE),
        )
    }
}

@Composable
private fun Block(
    block: ResultBlock,
    content: @Composable () -> Unit,
) {
    Box(modifier = Modifier.fillMaxWidth().testTag(ResultTestTags.block(block))) { content() }
}

@Composable
private fun HeaderBlock(
    state: ResultUiState.Ready,
    onKeep: () -> Unit,
    onDiscard: () -> Unit,
) {
    val header = state.header
    val time = LocalTimeFormatter.current
    LearnRunCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            VerdictText(header.verdict)
            XpBadgeLabel(state.xp)
        }
        when (header.shortRun) {
            ShortRunNotice.ASK -> ShortRunQuestion(onKeep, onDiscard)
            ShortRunNotice.KEPT_WITHOUT_JUDGEMENT -> SectionBody(stringResource(R.string.report_short_kept))
            ShortRunNotice.NOT_JUDGED -> SectionBody(stringResource(R.string.report_short_not_judged))
            null -> Unit
        }
        if (header.isInterval) {
            // 인터벌은 통과와 빠른 구간 평균 달성률만. 비율 줄·구간 페이스 고르기는 없다(FR-008).
            header.intervalAchievementPercent?.let {
                SectionBody(stringResource(R.string.report_interval_ratio_line, it, header.thresholdPercent))
            }
        } else {
            header.ratioPercent?.let { SectionBody(stringResource(R.string.report_ratio_line, it, header.thresholdPercent)) }
            header.splitEvenness?.let { line ->
                LabelValueRow(
                    label = stringResource(R.string.report_split_evenness_label),
                    value =
                        stringResource(R.string.report_split_evenness_value, line.percent) + " · " +
                            stringResource(evennessLabel(line.evenness)),
                )
            }
        }
        header.record?.let { record ->
            LabelValueRow(
                label = stringResource(R.string.report_record_label),
                value =
                    when (record) {
                        is RecordLine.Measured -> time.elapsed(record.movingMs)
                        RecordLine.Calculating -> stringResource(R.string.report_record_calculating)
                        RecordLine.NotReached -> stringResource(R.string.report_record_not_reached)
                    },
            )
        }
        header.durationGoalAchieved?.let { achieved ->
            SectionBody(stringResource(if (achieved) R.string.report_duration_goal_achieved else R.string.report_duration_goal_missed))
        }
    }
}

@Composable
private fun VerdictText(verdict: Verdict) {
    val colors = LearnRunTheme.colors
    val (text, color) =
        when (verdict) {
            Verdict.PASSED -> R.string.report_verdict_passed to colors.successText

            // 미통과에도 불이익을 표현하지 않는다.
            Verdict.FAILED -> R.string.report_verdict_failed to colors.textStrong

            Verdict.PENDING -> R.string.report_verdict_pending to colors.textSecondary

            Verdict.NONE -> return
        }
    Text(
        text = stringResource(text),
        modifier = Modifier.testTag(ResultTestTags.VERDICT),
        style = LearnRunTheme.typography.headline,
        color = color,
    )
}

@Composable
private fun ShortRunQuestion(
    onKeep: () -> Unit,
    onDiscard: () -> Unit,
) {
    SectionTitle(stringResource(R.string.report_short_question))
    SectionBody(stringResource(R.string.report_short_question_detail))
    Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
        LearnRunPrimaryButton(
            text = stringResource(R.string.report_short_keep),
            onClick = onKeep,
            modifier = Modifier.weight(1f).testTag(ResultTestTags.SHORT_KEEP),
        )
        LearnRunSecondaryButton(
            text = stringResource(R.string.report_short_discard),
            onClick = onDiscard,
            modifier = Modifier.weight(1f).testTag(ResultTestTags.SHORT_DISCARD),
        )
    }
}

@Composable
private fun SummaryBlock(summary: ResultSummary) {
    val time = LocalTimeFormatter.current
    val notMeasured = stringResource(R.string.report_summary_not_measured)
    LearnRunCard {
        LabelValueRow(
            stringResource(R.string.report_summary_distance),
            stringResource(
                R.string.report_summary_distance_value,
                String.format(
                    Locale.KOREA,
                    "%.2f",
                    summary.distanceMeters / METERS_PER_KM,
                ),
            ),
        )
        LabelValueRow(stringResource(R.string.report_summary_time), time.elapsed(summary.movingMs))
        LabelValueRow(stringResource(R.string.report_summary_pace), summary.averagePaceSecPerKm?.let(time::pace) ?: notMeasured)
        LabelValueRow(
            stringResource(R.string.report_summary_cadence),
            summary.cadenceSpm?.let { stringResource(R.string.report_summary_cadence_value, it) } ?: notMeasured,
        )
        LabelValueRow(
            stringResource(R.string.report_summary_steps),
            summary.stepCount?.let { stringResource(R.string.report_summary_steps_value, it) } ?: notMeasured,
        )
        LabelValueRow(
            stringResource(R.string.report_summary_calories),
            summary.caloriesKcal?.let { stringResource(R.string.report_summary_calories_value, it) } ?: notMeasured,
        )
    }
}

@Composable
private fun ImprovementBlock(improvement: ImprovementLine) {
    LearnRunCard {
        SectionTitle(stringResource(R.string.report_improvement_title))
        // FATIGUE는 008 문구 그대로, 나머지는 ReportPhrases(checkCoachPhrases 검사 대상) 문구다.
        SectionBody(improvement.text)
    }
}

/** 추천 문구와 "알겠어요" 버튼 하나(FR-021). 누른 뒤에는 버튼을 거둔다. 004에는 아무것도 넘기지 않는다. */
@Composable
private fun RecommendationBlock(
    line: RecommendationLine,
    onAcknowledge: () -> Unit,
) {
    LearnRunCard {
        SectionTitle(stringResource(R.string.report_recommendation_title))
        SectionBody(ReportPhrases.text(line.phraseKey))
        if (!line.acknowledged) {
            LearnRunSecondaryButton(
                text = stringResource(R.string.report_recommendation_acknowledge),
                onClick = onAcknowledge,
                modifier = Modifier.testTag(ResultTestTags.RECOMMENDATION_ACKNOWLEDGE),
            )
        }
    }
}

private fun evennessLabel(evenness: SplitEvenness): Int =
    when (evenness) {
        SplitEvenness.EVEN -> R.string.report_split_evenness_even
        SplitEvenness.NORMAL -> R.string.report_split_evenness_normal
        SplitEvenness.UNEVEN -> R.string.report_split_evenness_uneven
    }

private const val METERS_PER_KM = 1_000.0
