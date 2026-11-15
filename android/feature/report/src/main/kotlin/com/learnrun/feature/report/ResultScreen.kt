package com.learnrun.feature.report

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.chart.PaceFlowChart
import com.learnrun.core.designsystem.chart.PaceFlowChartModel
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunGoalProgress
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.component.LearnRunPrimaryButton
import com.learnrun.core.designsystem.component.LearnRunRoundIconButton
import com.learnrun.core.designsystem.component.LearnRunSoftIconTile
import com.learnrun.core.designsystem.component.LearnRunTag
import com.learnrun.core.designsystem.component.LearnRunTagTone
import com.learnrun.core.designsystem.component.LearnRunTimeSummary
import com.learnrun.core.designsystem.component.LocalNavIslandInset
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.route.RouteMapData
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.report.coaching.ReportPhrases
import com.learnrun.core.domain.report.slot.AiFeedbackState
import com.learnrun.feature.report.card.RecordCardScreen
import com.learnrun.feature.report.card.RecordCardSection
import com.learnrun.feature.report.card.RecordCardViewModel
import com.learnrun.feature.report.card.rememberRecordCardController
import com.learnrun.feature.report.route.RouteMap
import com.learnrun.feature.report.sections.AiFeedbackSlotSection
import com.learnrun.feature.report.sections.FatigueSlotSection
import com.learnrun.feature.report.sections.SectionBody
import com.learnrun.feature.report.sections.SectionTitle
import com.learnrun.feature.report.sections.XpBadgeLabel
import java.util.Locale
import com.learnrun.core.designsystem.R as DesignR

/** 결과 화면 블록. 순서는 spec FR-008·contracts/screen-slots.md 그대로다. XP 자리는 판정 줄 안에 있다. */
enum class ResultBlock {
    HEADER,

    // 판정 그래프(FR-041). 판정 값이 있는 기록 도전·기록 유지만.
    PACE_FLOW,
    ROUTE,
    SUMMARY,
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
    const val RECOMMENDATION_AI_REASON = "report_recommendation_ai_reason"
    const val VERDICT = "report_verdict"
    const val SHORT_KEEP = "report_short_keep"
    const val SHORT_DISCARD = "report_short_discard"
    const val CLOSE = "report_close"
    const val DETAILS = "report_details"
    const val CELEBRATION = "report_celebration"
    const val SHARE_CARD = "report_share_card"

    fun block(block: ResultBlock): String = "report_block_${block.name}"
}

/**
 * 다른 스펙·다른 스토리가 채우는 화면 자리. 비어 있으면 그 블록은 빠지고 나머지 순서는 그대로다(FR-013).
 * - [recordCard]: US5 오늘의 한 장. [ResultRoute]가 `RecordCardViewModel`을 받으면 자동 카드와 "오늘의 한 장" 버튼으로 채운다.
 * - [onOpenDetails]: US4 지표 그래프("자세히 보기", FR-012).
 * - [routeMap]: 경로 블록. 기본은 [RouteMap](카카오맵 또는 RouteCanvas).
 * - [onShareCard]: 아래 "인증하기" 키. 오늘의 한 장 카메라를 연다(T141). 없으면 닫기 키만 둔다.
 * 비교 대상 축하(T046)는 자리가 아니라 상태([ResultUiState.Ready.celebration])로 받아 [CelebrationBanner]로 그린다.
 * 체감 강도(T052)도 상태([ResultUiState.Ready.asksPerceivedExertion])로 정해 [PerceivedExertionPicker]로 그린다.
 */
class ResultScreenSlots(
    val recordCard: (@Composable () -> Unit)? = null,
    val onOpenDetails: (() -> Unit)? = null,
    val routeMap: @Composable (route: RouteMapData, modifier: Modifier) -> Unit = { route, modifier -> RouteMap(route, modifier) },
    val onShareCard: (() -> Unit)? = null,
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
    // 오늘의 한 장(US5). 사진을 찍거나 고르면 카드 화면을 결과 화면 대신 그리고, 뒤로 가면 결과 화면으로 돌아온다.
    val card = recordCard?.let { rememberRecordCardController(it) }
    if (recordCard != null && card != null && card.state.editing) {
        RecordCardScreen(
            state = card.state,
            photo = card.photo,
            onToggleComparison = recordCard::toggleComparison,
            onShare = card.share,
            onBack = recordCard::closeEditor,
            onShareFailed = recordCard::onShareFailed,
            modifier = modifier,
            onRetake = card.pick,
            onPickFromAlbum = card.pickFromAlbum,
        )
        return
    }
    val cardContent = (state as? ResultUiState.Ready)?.card
    val screenSlots =
        if (card == null || cardContent == null) {
            slots
        } else {
            ResultScreenSlots(
                recordCard = {
                    RecordCardSection(
                        content = cardContent,
                        message = card.state.message,
                        onPick = card.pick,
                        onAutoCardRendered = viewModel::onAutoCardRendered,
                        onPickFromAlbum = card.pickFromAlbum,
                    )
                },
                onOpenDetails = slots.onOpenDetails,
                routeMap = slots.routeMap,
                onShareCard = card.pick,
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
    onPerceivedExertion: (Int) -> Unit,
    onAiFeedbackHelpful: () -> Unit,
    slots: ResultScreenSlots,
    modifier: Modifier,
) {
    val spacing = LearnRunTheme.spacing
    val cardModifier = Modifier.padding(horizontal = spacing.screenHorizontal).fillMaxWidth()
    // 내용이 화면보다 짧으면 아래 키를 바닥에 붙이고, 길면 내용 뒤에 이어 스크롤한다.
    val navIslandInset = LocalNavIslandInset.current
    BoxWithConstraints(modifier = modifier) {
        val viewport = maxHeight
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = viewport)
                    // 하단 메뉴 아일랜드 아래까지 그릴 때는 아일랜드 높이(내비게이션 바 포함)만큼, 아니면 내비게이션 바만큼 띄운다.
                    .then(if (navIslandInset > 0.dp) Modifier.padding(bottom = navIslandInset) else Modifier.navigationBarsPadding())
                    .padding(bottom = spacing.xxl),
        ) {
            Block(ResultBlock.HEADER) { HeaderBlock(state, onKeep, onDiscard) }
            Column(
                modifier = Modifier.padding(top = spacing.xl),
                verticalArrangement = Arrangement.spacedBy(spacing.xl),
            ) {
                state.paceFlow?.let { model -> Block(ResultBlock.PACE_FLOW, cardModifier) { PaceFlowBlock(model) } }
                Block(ResultBlock.ROUTE, cardModifier) { RouteBlock(state, slots) }
                Block(ResultBlock.SUMMARY, cardModifier) { SummaryBlock(state.summary) }
                if (state.heartRateSparse) {
                    LearnRunTag(
                        text = stringResource(DesignR.string.heart_rate_sparse),
                        tone = LearnRunTagTone.WARNING,
                        modifier = Modifier.padding(horizontal = spacing.screenHorizontal),
                    )
                }
                state.fatigue?.let { model -> Block(ResultBlock.FATIGUE, cardModifier) { FatigueSlotSection(model) } }
                CoachCard(state, onAiFeedbackHelpful, slots.aiFeedbackConsentNotice, cardModifier)
                // 고를 때마다 저장한다. 고르지 않고 닫으면 비어 있고 011 상세에서 나중에 고른다(FR-015).
                if (state.asksPerceivedExertion) {
                    Block(ResultBlock.PERCEIVED_EXERTION, cardModifier) {
                        PerceivedExertionPicker(state.perceivedExertion, onPerceivedExertion)
                    }
                }
                val celebration = state.celebration
                if (celebration != null || slots.recordCard != null || slots.onOpenDetails != null) {
                    Block(ResultBlock.FOOTER, cardModifier) {
                        Column(verticalArrangement = Arrangement.spacedBy(spacing.lg)) {
                            celebration?.let { CelebrationBanner(it, onCelebrationShown) }
                            slots.onOpenDetails?.let { open -> GraphLinkCard(open) }
                            slots.recordCard?.invoke()
                        }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            BottomKeys(onShareCard = slots.onShareCard, onClose = onClose)
        }
    }
}

@Composable
private fun Block(
    block: ResultBlock,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(modifier = modifier.fillMaxWidth().testTag(ResultTestTags.block(block))) { content() }
}

/** 아래 키: "인증하기"(오늘의 한 장 사진 고르기)와 닫기. 인증하기 자리가 없으면 닫기만 둔다. */
@Composable
private fun BottomKeys(
    onShareCard: (() -> Unit)?,
    onClose: () -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = spacing.xl).padding(top = spacing.xxl),
        horizontalArrangement = Arrangement.spacedBy(spacing.md, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onShareCard != null) {
            LearnRunKeycapButton(
                text = stringResource(R.string.report_share_card),
                onClick = onShareCard,
                leadingIcon = DesignR.drawable.ic_lucide_send,
                modifier = Modifier.weight(1f).testTag(ResultTestTags.SHARE_CARD),
            )
        }
        LearnRunRoundIconButton(
            icon = DesignR.drawable.ic_lucide_x,
            contentDescription = stringResource(R.string.report_close),
            onClick = onClose,
            modifier = Modifier.testTag(ResultTestTags.CLOSE),
        )
    }
}

/** 머리: 하늘·섬·종류 알약·XP, 판정 태그·제목, 판정 카드. XP 자리는 판정 줄과 같은 블록 안이다(FR-008). */
@Composable
private fun HeaderBlock(
    state: ResultUiState.Ready,
    onKeep: () -> Unit,
    onDiscard: () -> Unit,
) {
    val header = state.header
    val hero = state.hero
    val spacing = LearnRunTheme.spacing
    val colors = LearnRunTheme.colors
    Column(Modifier.fillMaxWidth().background(resultSky(hero?.stage))) {
        Column(
            modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(top = spacing.xxl * 2),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            hero?.let { HeroChip(it) }
            val stage = hero?.stage
            if (stage != null) {
                HeroIsland(stage = stage, verdict = header.verdict, badge = { XpBadgeLabel(state.xp) })
            } else {
                XpBadgeLabel(state.xp, Modifier.padding(vertical = spacing.lg))
            }
        }
        Column(
            modifier = Modifier.padding(horizontal = spacing.xxl).padding(top = spacing.lg, bottom = spacing.xl),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            VerdictTag(header.verdict)
            Text(text = headline(state), style = LearnRunTheme.typography.headlineLarge, color = colors.textPrimary)
            subtitle(state)?.let { Text(text = it, style = LearnRunTheme.typography.bodySmall, color = colors.textSecondary) }
        }
        VerdictCard(state, onKeep, onDiscard, Modifier.padding(horizontal = spacing.screenHorizontal).fillMaxWidth())
    }
}

@Composable
private fun VerdictTag(verdict: Verdict) {
    val (text, tone) =
        when (verdict) {
            Verdict.PASSED -> R.string.report_verdict_passed to LearnRunTagTone.SUCCESS

            // 미통과에도 불이익을 표현하지 않는다.
            Verdict.FAILED -> R.string.report_verdict_failed to LearnRunTagTone.NEUTRAL

            Verdict.PENDING -> R.string.report_verdict_pending to LearnRunTagTone.NEUTRAL

            Verdict.NONE -> return
        }
    LearnRunTag(text = stringResource(text), tone = tone, modifier = Modifier.testTag(ResultTestTags.VERDICT))
}

@Composable
private fun headline(state: ResultUiState.Ready): String {
    val header = state.header
    val stage = state.hero?.stage
    return when {
        header.shortRun != null -> stringResource(R.string.report_headline_none)
        header.verdict == Verdict.PENDING -> stringResource(R.string.report_headline_pending)
        header.verdict == Verdict.FAILED -> stringResource(R.string.report_headline_failed)
        header.verdict == Verdict.PASSED && stage != null -> stringResource(R.string.report_headline_passed_stage, stage)
        header.verdict == Verdict.PASSED -> stringResource(R.string.report_headline_passed)
        else -> stringResource(R.string.report_headline_none)
    }
}

@Composable
private fun subtitle(state: ResultUiState.Ready): String? =
    when {
        state.header.shortRun != null -> null
        state.header.verdict == Verdict.PENDING -> stringResource(R.string.report_subtitle_pending)
        state.header.verdict == Verdict.FAILED -> stringResource(R.string.report_subtitle_failed)
        state.header.verdict == Verdict.PASSED -> stringResource(R.string.report_subtitle_passed)
        else -> stringResource(R.string.report_subtitle_none)
    }

/**
 * 판정 카드. 목표 페이스를 지킨 시간과 기준, 비율 막대, 판정에 쓴 줄들.
 * 큰 숫자 묶음은 "목표 페이스를 지킨 시간 N% · 기준 70%" 한 문장으로 읽힌다.
 */
@Composable
private fun VerdictCard(
    state: ResultUiState.Ready,
    onKeep: () -> Unit,
    onDiscard: () -> Unit,
    modifier: Modifier,
) {
    val header = state.header
    val time = LocalTimeFormatter.current
    val spacing = LearnRunTheme.spacing
    val colors = LearnRunTheme.colors
    LearnRunCard(modifier = modifier, verticalArrangement = Arrangement.spacedBy(spacing.md)) {
        when (header.shortRun) {
            ShortRunNotice.ASK -> ShortRunQuestion(onKeep, onDiscard)
            ShortRunNotice.KEPT_WITHOUT_JUDGEMENT -> SectionBody(stringResource(R.string.report_short_kept))
            ShortRunNotice.NOT_JUDGED -> SectionBody(stringResource(R.string.report_short_not_judged))
            null -> RatioSection(state)
        }
        val rows =
            header.splitEvenness != null || header.record != null || header.durationGoalAchieved != null || header.paceCollapsed ||
                header.distanceGoalAchieved != null || header.fixedTimeDistance != null || header.resultSummary?.goal != null ||
                header.resultSummary?.endReason != null
        if (rows) {
            HorizontalDivider(color = colors.line)
            if (header.paceCollapsed) {
                CheckRow(good = false) {
                    Text(
                        text = stringResource(R.string.report_pace_collapse_label),
                        style = LearnRunTheme.typography.label,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = stringResource(R.string.report_pace_collapse_value),
                        style = LearnRunTheme.typography.bodySmall,
                        color = colors.textStrong,
                    )
                }
            }
            header.fixedTimeDistance?.let { fixed ->
                val good =
                    when (fixed) {
                        is FixedTimeDistanceLine.Measured -> fixed.met
                        FixedTimeDistanceLine.Calculating -> null
                        FixedTimeDistanceLine.NotReached -> false
                    }
                CheckRow(good = good) {
                    Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                        val text =
                            when (fixed) {
                                is FixedTimeDistanceLine.Measured -> {
                                    stringResource(
                                        R.string.report_fixed_distance_value,
                                        (fixed.fixedDurationMs / 60_000).toInt(),
                                        String.format(Locale.KOREA, "%.1f", fixed.distanceMeters / METERS_PER_KM),
                                        String.format(Locale.KOREA, "%.1f", fixed.targetMeters / METERS_PER_KM),
                                    )
                                }

                                FixedTimeDistanceLine.Calculating -> {
                                    stringResource(R.string.report_record_calculating)
                                }

                                FixedTimeDistanceLine.NotReached -> {
                                    stringResource(R.string.report_fixed_duration_not_reached)
                                }
                            }
                        Text(text, style = LearnRunTheme.typography.bodySmall, color = colors.textStrong)
                        if (fixed is FixedTimeDistanceLine.Measured && !fixed.met) {
                            Text(
                                stringResource(R.string.report_fixed_distance_missed),
                                style = LearnRunTheme.typography.bodySmall,
                                color = colors.textStrong,
                            )
                        }
                    }
                }
            }
            header.record?.let { record ->
                val good =
                    when (record) {
                        is RecordLine.Measured -> record.met
                        RecordLine.Calculating -> null
                        RecordLine.NotReached -> false
                    }
                CheckRow(good = good) {
                    Text(stringResource(R.string.report_record_label), style = LearnRunTheme.typography.label, color = colors.textPrimary)
                    Text(
                        text =
                            when (record) {
                                is RecordLine.Measured -> {
                                    record.targetMs?.let {
                                        stringResource(R.string.report_record_vs_target, time.elapsed(record.movingMs), time.elapsed(it))
                                    } ?: time.elapsed(record.movingMs)
                                }

                                RecordLine.Calculating -> {
                                    stringResource(R.string.report_record_calculating)
                                }

                                RecordLine.NotReached -> {
                                    stringResource(R.string.report_record_not_reached)
                                }
                            },
                        style = LearnRunTheme.typography.bodySmall,
                        color = colors.textStrong,
                    )
                }
            }
            header.resultSummary?.goal?.let { goal ->
                CheckRow(good = goal.achieved) {
                    LearnRunGoalProgress(
                        goal.isDuration,
                        if (goal.isDuration) time.elapsed(goal.target.toLong()) else "${kilometers(goal.target)}km",
                        goal.actual?.let { if (goal.isDuration) time.elapsed(it.toLong()) else "${kilometers(it)}km" },
                        goal.achieved,
                    )
                }
            }
            header.distanceGoalAchieved?.takeIf { header.resultSummary?.goal == null }?.let { achieved ->
                CheckRow(good = achieved) {
                    Text(
                        text =
                            stringResource(
                                if (achieved) R.string.report_distance_goal_achieved else R.string.report_distance_goal_missed,
                            ),
                        style = LearnRunTheme.typography.bodySmall,
                        color = colors.textStrong,
                    )
                }
            }
            header.durationGoalAchieved?.takeIf { header.resultSummary?.goal == null }?.let { achieved ->
                CheckRow(good = achieved) {
                    Text(
                        text =
                            stringResource(
                                if (achieved) R.string.report_duration_goal_achieved else R.string.report_duration_goal_missed,
                            ),
                        style = LearnRunTheme.typography.bodySmall,
                        color = colors.textStrong,
                    )
                }
            }
            header.resultSummary?.endReason?.let { reason ->
                Text(stringResource(endReasonText(reason)), style = LearnRunTheme.typography.caption, color = colors.textSecondary)
            }
            header.splitEvenness?.let { line ->
                CheckRow(good = line.evenness != SplitEvenness.UNEVEN) {
                    Text(
                        text = stringResource(R.string.report_split_evenness_label),
                        style = LearnRunTheme.typography.label,
                        color = colors.textPrimary,
                    )
                    Text(
                        text =
                            stringResource(R.string.report_split_evenness_value, line.percent) + " · " +
                                stringResource(evennessLabel(line.evenness)),
                        style = LearnRunTheme.typography.bodySmall,
                        color = colors.textStrong,
                    )
                }
            }
        }
    }
}

@Composable
private fun RatioSection(state: ResultUiState.Ready) {
    val header = state.header
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val percent = header.ratioPercent
    val label = stringResource(R.string.report_ratio_label)
    val sentence = percent?.let { stringResource(R.string.report_ratio_line, it, header.thresholdPercent) }
    Row(verticalAlignment = Alignment.Top) {
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .then(if (sentence != null) Modifier.clearAndSetSemantics { text = AnnotatedString(sentence) } else Modifier),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            Text(text = label, style = LearnRunTheme.typography.labelSmall, color = colors.textStrong)
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                if (percent != null) {
                    Text(
                        text = stringResource(R.string.report_percent, percent),
                        style = LearnRunTheme.typography.numberBig,
                        color = colors.textPrimary,
                        modifier = Modifier.alignByBaseline(),
                    )
                    Text(
                        text = stringResource(R.string.report_threshold, header.thresholdPercent),
                        style = LearnRunTheme.typography.labelSmall,
                        color = colors.textStrong,
                        modifier = Modifier.alignByBaseline(),
                    )
                } else {
                    // 판정 중에는 숫자 자리를 비워 둔다.
                    Box(
                        Modifier
                            .width(LearnRunTheme.sizes.mapPreview / 2)
                            .height(LearnRunTheme.sizes.choiceTile - spacing.md)
                            .clip(LearnRunTheme.shapes.badge)
                            .background(colors.surfaceTint),
                    )
                    Text(
                        text = stringResource(R.string.report_threshold, header.thresholdPercent),
                        style = LearnRunTheme.typography.labelSmall,
                        color = colors.textStrong,
                        modifier = Modifier.align(Alignment.CenterVertically),
                    )
                }
            }
        }
        if (header.verdict == Verdict.PASSED) {
            // 위 판정 태그와 같은 내용이라 읽지 않는다.
            Box(Modifier.clearAndSetSemantics {}) {
                LearnRunTag(text = stringResource(R.string.report_verdict_passed), tone = LearnRunTagTone.SUCCESS)
            }
        }
    }
    val threshold = header.thresholdPercent / PERCENT
    RatioBar(ratio = percent?.let { it / PERCENT }, threshold = threshold, passed = header.verdict == Verdict.PASSED)
    RatioCaption(range = paceRangeText(state.hero), threshold = threshold, thresholdPercent = header.thresholdPercent)
}

@Composable
private fun ShortRunQuestion(
    onKeep: () -> Unit,
    onDiscard: () -> Unit,
) {
    SectionTitle(stringResource(R.string.report_short_question))
    SectionBody(stringResource(R.string.report_short_question_detail))
    Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
        LearnRunKeycapButton(
            text = stringResource(R.string.report_short_keep),
            onClick = onKeep,
            modifier = Modifier.weight(1f).testTag(ResultTestTags.SHORT_KEEP),
        )
        LearnRunKeycapButton(
            text = stringResource(R.string.report_short_discard),
            onClick = onDiscard,
            style = LearnRunKeycapStyle.SECONDARY,
            modifier = Modifier.weight(1f).testTag(ResultTestTags.SHORT_DISCARD),
        )
    }
}

@Composable
private fun RouteBlock(
    state: ResultUiState.Ready,
    slots: ResultScreenSlots,
) {
    LearnRunCard(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle(stringResource(R.string.report_route_title), Modifier.weight(1f))
            Text(
                text = stringResource(R.string.report_route_distance, kilometers(state.summary.distanceMeters)),
                style = LearnRunTheme.typography.caption,
                color = LearnRunTheme.colors.textSecondary,
            )
        }
        Box(Modifier.fillMaxWidth().clip(LearnRunTheme.shapes.inset)) {
            slots.routeMap(state.route, Modifier.fillMaxWidth())
        }
    }
}

/** 판정 그래프 카드. 판정에 쓴 3분 평균 페이스가 목표 범위 띠 안에 얼마나 있었는지와 추세를 보여 준다. */
@Composable
private fun PaceFlowBlock(model: PaceFlowChartModel) {
    LearnRunCard(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
        Text(
            stringResource(R.string.report_pace_flow_title),
            style = LearnRunTheme.typography.label,
            color = LearnRunTheme.colors.textPrimary,
        )
        PaceFlowChart(model)
    }
}

@Composable
private fun SummaryBlock(summary: ResultSummary) {
    val time = LocalTimeFormatter.current
    val notMeasured = stringResource(R.string.report_summary_not_measured)
    LearnRunCard(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.lg)) {
        Row {
            StatCell(
                numberWithUnit(stringResource(R.string.report_summary_distance_value, kilometers(summary.distanceMeters))),
                stringResource(R.string.report_summary_distance),
            )
            StatCell(AnnotatedString(time.elapsed(summary.movingMs)), stringResource(R.string.report_summary_moving_time))
            StatCell(
                AnnotatedString(summary.averagePaceSecPerKm?.let(time::pace) ?: notMeasured),
                stringResource(R.string.report_summary_pace),
            )
        }
        Row {
            // 단위는 이름 칸에 둔다(케이던스 spm·칼로리 kcal).
            StatCell(
                AnnotatedString(summary.cadenceSpm?.toString() ?: notMeasured),
                stringResource(R.string.report_summary_cadence_short),
            )
            StatCell(
                AnnotatedString(summary.stepCount?.let { String.format(Locale.KOREA, "%,d", it) } ?: notMeasured),
                stringResource(R.string.report_summary_steps_short),
            )
            StatCell(
                AnnotatedString(summary.caloriesKcal?.toString() ?: notMeasured),
                stringResource(R.string.report_summary_calories_short),
            )
        }
        LearnRunTimeSummary(
            totalTime = summary.elapsedMs?.let(time::elapsed),
            restTime = summary.restMs?.takeIf { it > 0 }?.let(time::elapsed),
        )
    }
}

/** 다음에 고칠 점·다음 러닝 제안·코치 한마디를 카드 하나에 모은다. 블록은 따로 둬서 순서와 빠짐을 그대로 지킨다. */
@Composable
private fun CoachCard(
    state: ResultUiState.Ready,
    onAiFeedbackHelpful: () -> Unit,
    aiFeedbackConsentNotice: (@Composable () -> Unit)?,
    modifier: Modifier,
) {
    LearnRunCard(modifier = modifier, verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xl)) {
        Block(ResultBlock.IMPROVEMENT) { ImprovementBlock(state.improvement) }
        state.recommendation?.let { line ->
            Block(ResultBlock.RECOMMENDATION) { RecommendationBlock(line) }
        }
        if (state.aiFeedback?.state == AiFeedbackState.CONSENT_OFF) {
            aiFeedbackConsentNotice?.let { notice -> Block(ResultBlock.AI_FEEDBACK) { notice() } }
        } else if (state.aiFeedback?.state == AiFeedbackState.WAITING || state.aiFeedback?.state == AiFeedbackState.READY) {
            Block(ResultBlock.AI_FEEDBACK) { AiFeedbackSlotSection(state.aiFeedback, onHelpful = onAiFeedbackHelpful) }
        }
    }
}

@Composable
private fun ImprovementBlock(improvement: ImprovementLine) {
    CoachRow(icon = DesignR.drawable.ic_lucide_target, label = stringResource(R.string.report_coach_fix), tone = CoachTone.WARM) {
        // FATIGUE는 008 문구 그대로, 나머지는 ReportPhrases(checkCoachPhrases 검사 대상) 문구다.
        SectionBody(improvement.text)
    }
}

/** 추천 문구와 "알겠어요" 버튼 하나(FR-021). 누른 뒤에는 버튼을 거둔다. 004에는 아무것도 넘기지 않는다. */
@Composable
private fun RecommendationBlock(line: RecommendationLine) {
    CoachRow(
        icon = DesignR.drawable.ic_lucide_arrow_right,
        label = stringResource(R.string.report_coach_recommendation),
        tone = CoachTone.BLUE,
    ) {
        SectionBody(line.levelGuidance?.let(ReportPhrases::levelText) ?: ReportPhrases.text(line.phraseKey))
        line.aiReason?.let { reason ->
            // 018 US7: 로딩 표시·고정 높이 없이 도착하면 추천 문구 아래에 붙인다(research R21).
            Text(
                text = reason,
                style = LearnRunTheme.typography.bodySmall,
                color = LearnRunTheme.colors.textSecondary,
                modifier = Modifier.padding(top = LearnRunTheme.spacing.xxs).testTag(ResultTestTags.RECOMMENDATION_AI_REASON),
            )
        }
    }
}

/** "결과 그래프" 한 줄 카드. 누르면 지표 그래프(자세히 보기, FR-012)를 연다. */
@Composable
private fun GraphLinkCard(onOpen: () -> Unit) {
    val colors = LearnRunTheme.colors
    val details = stringResource(R.string.report_details)
    LearnRunCard(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClickLabel = details, role = Role.Button, onClick = onOpen)
                .testTag(ResultTestTags.DETAILS),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md), verticalAlignment = Alignment.CenterVertically) {
            LearnRunSoftIconTile(
                icon = DesignR.drawable.ic_lucide_activity,
                background = colors.surfaceTint,
                lip = colors.cardLip,
                tint = colors.primaryText,
            )
            Column(Modifier.weight(1f)) {
                SectionTitle(stringResource(R.string.report_graph_title))
                Text(stringResource(R.string.report_graph_metrics), style = LearnRunTheme.typography.caption, color = colors.textSecondary)
            }
            Icon(
                painter = painterResource(DesignR.drawable.ic_lucide_chevron_right),
                contentDescription = details,
                tint = colors.textSecondary,
                modifier = Modifier.size(LearnRunTheme.sizes.icon),
            )
        }
    }
}

private fun kilometers(meters: Double): String = String.format(Locale.KOREA, "%.2f", meters / METERS_PER_KM)

private fun evennessLabel(evenness: SplitEvenness): Int =
    when (evenness) {
        SplitEvenness.EVEN -> R.string.report_split_evenness_even
        SplitEvenness.NORMAL -> R.string.report_split_evenness_normal
        SplitEvenness.UNEVEN -> R.string.report_split_evenness_uneven
    }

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

private const val PERCENT = 100f
