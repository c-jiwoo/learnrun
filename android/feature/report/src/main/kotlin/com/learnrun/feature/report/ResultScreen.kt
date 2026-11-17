package com.learnrun.feature.report

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.chart.ChartAxis
import com.learnrun.core.designsystem.chart.ChartColor
import com.learnrun.core.designsystem.chart.ChartPoint
import com.learnrun.core.designsystem.chart.ChartRange
import com.learnrun.core.designsystem.chart.LineChart
import com.learnrun.core.designsystem.chart.LineChartSeries
import com.learnrun.core.designsystem.chart.PaceFlowChart
import com.learnrun.core.designsystem.chart.PaceFlowLegend
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunInfoButton
import com.learnrun.core.designsystem.component.LearnRunInfoCardTitle
import com.learnrun.core.designsystem.component.LearnRunInfoSheet
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.component.LearnRunPrimaryButton
import com.learnrun.core.designsystem.component.LearnRunRoundIconButton
import com.learnrun.core.designsystem.component.LearnRunStatusPill
import com.learnrun.core.designsystem.component.LearnRunStatusPillTone
import com.learnrun.core.designsystem.component.LearnRunTag
import com.learnrun.core.designsystem.component.LearnRunTagTone
import com.learnrun.core.designsystem.component.LocalNavIslandInset
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.route.RouteMapData
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.report.coaching.ReportPhrases
import com.learnrun.core.domain.report.slot.AiFeedbackState
import com.learnrun.core.domain.report.slot.FatigueSectionModel
import com.learnrun.core.domain.report.slot.FatigueSectionState
import com.learnrun.feature.report.card.RecordCardScreen
import com.learnrun.feature.report.card.RecordCardSection
import com.learnrun.feature.report.card.RecordCardViewModel
import com.learnrun.feature.report.card.rememberRecordCardController
import com.learnrun.feature.report.route.RouteMap
import com.learnrun.feature.report.sections.AiFeedbackSlotSection
import com.learnrun.feature.report.sections.CardTitle
import com.learnrun.feature.report.sections.SectionBody
import com.learnrun.feature.report.sections.XpBadgeLabel
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import com.learnrun.core.designsystem.R as DesignR

/**
 * 결과 화면 블록. 러닝 결과와 기록 상세가 같은 순서로 그린다(2026-11-16, spec US6).
 * 기록 종류 → 기록 → 판정 → 페이스 흐름 → 달린 경로 → 피로도 → 코치 → 체감 강도 → 오늘의 한 장.
 */
enum class ResultBlock {
    HEADER,
    SUMMARY,
    VERDICT,

    // 판정 그래프(FR-041). 판정 값이 있는 기록 도전·기록 유지만.
    PACE_FLOW,
    ROUTE,
    FATIGUE,
    IMPROVEMENT,
    RECOMMENDATION,
    AI_FEEDBACK,
    PERCEIVED_EXERTION,

    // 오늘의 한 장
    FOOTER,
}

/** 러닝을 끝내고 바로 보는 결과([RESULT])인지, 기록 탭에서 지난 기록을 연 것([DETAIL])인지. */
enum class ResultScreenMode {
    // 위쪽 닫기. 짧은 러닝이면 "저장할까요?"를 묻는다.
    RESULT,

    // 위쪽 뒤로. 저장 질문 없이 "판정하지 않았어요"만 보인다.
    DETAIL,
}

object ResultTestTags {
    const val SCREEN = "report_result_screen"
    const val RECOMMENDATION_AI_REASON = "report_recommendation_ai_reason"
    const val VERDICT = "report_verdict"
    const val SHORT_KEEP = "report_short_keep"
    const val SHORT_DISCARD = "report_short_discard"
    const val CLOSE = "report_close"
    const val SHARE_CARD = "report_share_card"
    const val FAIL_REASON = "report_fail_reason"
    const val KIND = "report_kind"
    const val NOT_UPLOADED = "report_not_uploaded"
    const val COACH = "report_coach"

    fun block(block: ResultBlock): String = "report_block_${block.name}"

    fun check(kind: JudgeCheckKind): String = "report_check_${kind.name}"

    fun info(topic: ResultInfo): String = "report_info_${topic.name}"
}

/** i 버튼 설명 창 주제. */
enum class ResultInfo { VERDICT, PACE_FLOW, FATIGUE, ASSESSMENT }

/**
 * 다른 스펙·다른 스토리가 채우는 화면 자리. 비어 있으면 그 블록은 빠지고 나머지 순서는 그대로다(FR-013).
 * - [recordCard]: US5 오늘의 한 장. [ResultRoute]가 `RecordCardViewModel`을 받으면 자동 카드와 "오늘의 한 장" 버튼으로 채운다.
 * - [routeMap]: 경로 블록. 기본은 [RouteMap](카카오맵 또는 RouteCanvas).
 * - [onShareCard]: 아래 "공유하기" 키. 사진 촬영 없이 카드 편집 화면을 연다. 없으면 키를 두지 않는다.
 * 체감 강도(T052)는 상태([ResultUiState.Ready.asksPerceivedExertion])로 정해 [PerceivedExertionPicker]로 그린다.
 */
class ResultScreenSlots(
    val recordCard: (@Composable () -> Unit)? = null,
    val routeMap: @Composable (route: RouteMapData, modifier: Modifier) -> Unit = { route, modifier -> RouteMap(route, modifier) },
    val onShareCard: (() -> Unit)? = null,
    // feature 간 의존 없이 app이 010 안내와 001 설정 이동을 연결한다.
    val aiFeedbackConsentNotice: (@Composable () -> Unit)? = null,
)

/**
 * 결과 화면 진입점(T045). [onClose]는 화면을 닫는 동작으로, 들어온 경로에 따라 app 내비게이션이 정한다(FR-037, T047).
 * 기록 상세([ResultScreenMode.DETAIL])에서는 뒤로 가기다. 측정 기록이면 [onOpenAssessment]로 003 결과 흐름에 넘긴다.
 */
@Composable
fun ResultRoute(
    viewModel: ResultViewModel,
    onClose: () -> Unit,
    onOpenAssessment: (runId: String) -> Unit,
    modifier: Modifier = Modifier,
    slots: ResultScreenSlots = ResultScreenSlots(),
    recordCard: RecordCardViewModel? = null,
    mode: ResultScreenMode = ResultScreenMode.RESULT,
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
                routeMap = slots.routeMap,
                onShareCard = card.openEditor,
                aiFeedbackConsentNotice = slots.aiFeedbackConsentNotice,
            )
        }
    ResultScreen(
        state = state,
        onKeep = viewModel::keep,
        onDiscard = viewModel::discard,
        onClose = onClose,
        onOpenAssessment = onOpenAssessment,
        onPerceivedExertion = viewModel::selectPerceivedExertion,
        onAiFeedbackHelpful = viewModel::markAiFeedbackHelpful,
        modifier = modifier,
        slots = screenSlots,
        mode = mode,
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
    onPerceivedExertion: (Int) -> Unit = {},
    onAiFeedbackHelpful: () -> Unit = {},
    slots: ResultScreenSlots = ResultScreenSlots(),
    mode: ResultScreenMode = ResultScreenMode.RESULT,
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

        // 러닝 결과에서는 003이 유효·무효, 체감 강도, 사다리 선택을 맡는다. 무효면 003이 이유와 "다시 재기"만 보인다.
        is ResultUiState.Assessment -> {
            // 기록 상세에서 연 실력 측정은 다른 기록 상세와 같은 카드로 그린다(009 US7).
            if (mode == ResultScreenMode.DETAIL) {
                val detail = state.detail
                if (detail == null) {
                    Box(modifier = screenModifier)
                } else {
                    ReadyContent(
                        state = detail,
                        onKeep = onKeep,
                        onDiscard = onDiscard,
                        onClose = onClose,
                        onPerceivedExertion = onPerceivedExertion,
                        onAiFeedbackHelpful = onAiFeedbackHelpful,
                        slots = slots,
                        mode = mode,
                        modifier = screenModifier,
                    )
                }
                return
            }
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
                onPerceivedExertion = onPerceivedExertion,
                onAiFeedbackHelpful = onAiFeedbackHelpful,
                slots = slots,
                mode = mode,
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
    onPerceivedExertion: (Int) -> Unit,
    onAiFeedbackHelpful: () -> Unit,
    slots: ResultScreenSlots,
    mode: ResultScreenMode,
    modifier: Modifier,
) {
    val spacing = LearnRunTheme.spacing
    val cardModifier = Modifier.padding(horizontal = spacing.screenHorizontal).fillMaxWidth()
    val short = state.header.shortRun != null
    var info by remember { mutableStateOf<ResultInfo?>(null) }
    val navIslandInset = LocalNavIslandInset.current
    Column(
        modifier =
            modifier
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                // 하단 메뉴 아일랜드 아래까지 그릴 때는 아일랜드 높이(내비게이션 바 포함)만큼, 아니면 내비게이션 바만큼 띄운다.
                .then(if (navIslandInset > 0.dp) Modifier.padding(bottom = navIslandInset) else Modifier.navigationBarsPadding())
                .padding(bottom = spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(spacing.xl),
    ) {
        TopBar(mode, onClose)
        Block(ResultBlock.HEADER, cardModifier) { KindCard(state) }
        Block(ResultBlock.SUMMARY, cardModifier) { SummaryBlock(state.summary) }
        val assessment = state.assessment
        if (state.hero?.kind == RunKind.ASSESSMENT) {
            assessment?.let { Block(ResultBlock.VERDICT, cardModifier) { AssessmentResultCard(it) { info = ResultInfo.ASSESSMENT } } }
        } else {
            Block(ResultBlock.VERDICT, cardModifier) { VerdictCard(state, mode, onKeep, onDiscard) { info = ResultInfo.VERDICT } }
        }
        if (!short) {
            state.paceFlow?.let {
                // 실력 측정은 목표 범위·기준선이 없어 읽는 법 설명을 두지 않는다.
                val onInfo = if (state.hero?.kind == RunKind.ASSESSMENT) null else ({ info = ResultInfo.PACE_FLOW })
                Block(ResultBlock.PACE_FLOW, cardModifier) { PaceFlowBlock(state, onInfo) }
            }
        }
        Block(ResultBlock.ROUTE, cardModifier) { RouteBlock(state, slots) }
        if (!short) {
            Block(ResultBlock.FATIGUE, cardModifier) { FatigueBlock(state) { info = ResultInfo.FATIGUE } }
        }
        CoachCard(state, onAiFeedbackHelpful, slots.aiFeedbackConsentNotice, cardModifier)
        // 한 번 고르면 바꿀 수 없다. 고르지 않았으면 기록 상세에서 한 번 고를 수 있다(FR-015, 2026-11-16).
        // 실력 측정은 003이 저장한 값을 읽기만 한다.
        val readOnlyExertion = state.hero?.kind == RunKind.ASSESSMENT && state.perceivedExertion != null
        if ((state.asksPerceivedExertion || readOnlyExertion) && !short) {
            Block(ResultBlock.PERCEIVED_EXERTION, cardModifier) {
                PerceivedExertionPicker(state.perceivedExertion, onPerceivedExertion)
            }
        }
        slots.recordCard?.let { recordCard -> Block(ResultBlock.FOOTER, cardModifier) { recordCard() } }
        slots.onShareCard?.let { share ->
            LearnRunKeycapButton(
                text = stringResource(R.string.report_share_card),
                onClick = share,
                leadingIcon = DesignR.drawable.ic_lucide_send,
                modifier = cardModifier.testTag(ResultTestTags.SHARE_CARD),
            )
        }
    }
    info?.let { topic -> InfoSheet(topic, state) { info = null } }
}

@Composable
private fun Block(
    block: ResultBlock,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(modifier = modifier.fillMaxWidth().testTag(ResultTestTags.block(block))) { content() }
}

/** 위쪽 줄. 러닝 결과는 제목과 오른쪽 닫기, 기록 상세는 왼쪽 뒤로와 제목이다. */
@Composable
private fun TopBar(
    mode: ResultScreenMode,
    onClose: () -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = spacing.screenHorizontal).padding(top = spacing.lg),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        if (mode == ResultScreenMode.DETAIL) {
            LearnRunRoundIconButton(
                icon = DesignR.drawable.ic_lucide_chevron_left,
                contentDescription = stringResource(R.string.report_back),
                onClick = onClose,
                modifier = Modifier.testTag(ResultTestTags.CLOSE),
            )
        }
        Text(
            text = stringResource(if (mode == ResultScreenMode.DETAIL) R.string.report_detail_title else R.string.report_result_title),
            style = LearnRunTheme.typography.headline,
            color = LearnRunTheme.colors.textPrimary,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        if (mode == ResultScreenMode.RESULT) {
            LearnRunRoundIconButton(
                icon = DesignR.drawable.ic_lucide_x,
                contentDescription = stringResource(R.string.report_close),
                onClick = onClose,
                modifier = Modifier.testTag(ResultTestTags.CLOSE),
            )
        }
    }
}

/**
 * 기록 종류 카드. "기록 도전 +20 XP"와 날짜·시각. 받은 XP가 없으면 배지를 두지 않는다.
 * 서버에 아직 반영되지 않은 기록이면 "업로드 전" 배지를 붙인다. 011 기록 상세와 같은 주황 배지다.
 */
@Composable
private fun KindCard(state: ResultUiState.Ready) {
    val colors = LearnRunTheme.colors
    val kind =
        when (state.hero?.kind) {
            RunKind.MAINTENANCE -> R.string.report_hero_kind_maintenance
            RunKind.CHALLENGE -> R.string.report_hero_kind_challenge
            RunKind.ASSESSMENT -> R.string.report_hero_kind_assessment
            else -> null
        }
    LearnRunCard(
        modifier = Modifier.fillMaxWidth().testTag(ResultTestTags.KIND),
        verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
            kind?.let {
                Text(
                    stringResource(it),
                    style = LearnRunTheme.typography.headline,
                    color = colors.textPrimary,
                    modifier = Modifier.semantics { heading() },
                )
            }
            XpBadgeLabel(state.xp)
            if (state.notUploaded) {
                LearnRunStatusPill(
                    stringResource(R.string.report_not_uploaded),
                    modifier = Modifier.testTag(ResultTestTags.NOT_UPLOADED),
                    tone = LearnRunStatusPillTone.ORANGE,
                    small = true,
                )
            }
        }
        val startedAt = state.startedAt
        val zone = state.zoneId
        if (startedAt != null && zone != null) {
            Text(STARTED_AT_FORMAT.format(startedAt.atZone(zone)), style = LearnRunTheme.typography.bodySmall, color = colors.textSecondary)
        }
    }
}

/** 판정 카드. 목표 페이스 유지 비율과 기준, 막대, 목표 범위, 목표 거리·목표 시간·후반 페이스 줄. */
@Composable
private fun VerdictCard(
    state: ResultUiState.Ready,
    mode: ResultScreenMode,
    onKeep: () -> Unit,
    onDiscard: () -> Unit,
    onInfo: () -> Unit,
) {
    val header = state.header
    val spacing = LearnRunTheme.spacing
    LearnRunCard(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.md)) {
        val short = header.shortRun
        // 통과·실패 알약은 판정 전체 결과라 "목표 페이스 유지" 줄이 아니라 제목 줄에 둔다(2026-11-17).
        val title = stringResource(R.string.report_verdict_title)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
            LearnRunInfoCardTitle(title = title, modifier = Modifier.weight(1f))
            VerdictTag(header.verdict)
            if (short == null) LearnRunInfoButton(subject = title, onClick = onInfo)
        }
        when {
            short == ShortRunNotice.ASK && mode == ResultScreenMode.RESULT -> {
                ShortRunQuestion(onKeep, onDiscard)
            }

            short == ShortRunNotice.KEPT_WITHOUT_JUDGEMENT && mode == ResultScreenMode.RESULT -> {
                SectionBody(stringResource(R.string.report_short_kept))
            }

            short != null -> {
                SectionBody(stringResource(R.string.report_short_not_judged))
            }

            else -> {
                RatioSection(state)
                if (header.checks.isNotEmpty()) {
                    HorizontalDivider(color = LearnRunTheme.colors.line)
                    header.checks.forEach { CheckLine(it) }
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
    val time = LocalTimeFormatter.current
    val percent = header.ratioPercent
    // 큰 숫자 묶음은 한 문장으로 읽힌다. 실패 이유 태그도 그 문장에 붙여 읽는다.
    val sentenceRes = if (header.ratioFailReason) R.string.report_ratio_line_failed else R.string.report_ratio_line
    val sentence = percent?.let { stringResource(sentenceRes, it, header.thresholdPercent) }
    Row(verticalAlignment = Alignment.Top) {
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .then(if (sentence != null) Modifier.clearAndSetSemantics { text = AnnotatedString(sentence) } else Modifier),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                Text(
                    text = stringResource(R.string.report_ratio_label),
                    style = LearnRunTheme.typography.labelSmall,
                    color = colors.textStrong,
                )
                if (header.ratioFailReason) FailReasonTag()
            }
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                if (percent != null) {
                    Text(
                        text = stringResource(R.string.report_percent, percent),
                        style = LearnRunTheme.typography.numberBig,
                        color = colors.textPrimary,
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
                }
                Text(
                    text = stringResource(R.string.report_threshold, header.thresholdPercent),
                    style = LearnRunTheme.typography.labelSmall,
                    color = colors.textStrong,
                    modifier = if (percent != null) Modifier.alignByBaseline() else Modifier.align(Alignment.CenterVertically),
                )
            }
        }
    }
    val threshold = header.thresholdPercent / PERCENT
    RatioBar(ratio = percent?.let { it / PERCENT }, threshold = threshold, passed = percent != null && percent >= header.thresholdPercent)
    header.paceRange?.let {
        Text(
            text = stringResource(R.string.report_pace_range, time.pace(it.fastSecPerKm), time.pace(it.slowSecPerKm)),
            style = LearnRunTheme.typography.caption,
            color = colors.textSecondary,
        )
    }
}

@Composable
private fun VerdictTag(verdict: Verdict) {
    val (text, tone) =
        when (verdict) {
            Verdict.PASSED -> R.string.report_verdict_passed to LearnRunTagTone.SUCCESS

            // 실패에도 불이익을 표현하지 않는다.
            Verdict.FAILED -> R.string.report_verdict_failed to LearnRunTagTone.NEUTRAL

            Verdict.PENDING -> R.string.report_verdict_pending to LearnRunTagTone.NEUTRAL

            Verdict.NONE -> return
        }
    LearnRunTag(text = stringResource(text), tone = tone, modifier = Modifier.testTag(ResultTestTags.VERDICT))
}

@Composable
private fun FailReasonTag() {
    LearnRunTag(
        text = stringResource(R.string.report_fail_reason),
        tone = LearnRunTagTone.WARNING,
        modifier = Modifier.testTag(ResultTestTags.FAIL_REASON),
    )
}

/** 판정 줄 하나. 앞 원이 잘 됐는지 보이고, 실패 이유면 이름 옆에 태그를 붙인다. */
@Composable
private fun CheckLine(check: JudgeCheck) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val (value, note) = checkTexts(check.value)
    CheckRow(good = check.good, modifier = Modifier.testTag(ResultTestTags.check(check.kind))) {
        Column(verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                Text(stringResource(checkLabel(check.kind)), style = LearnRunTheme.typography.label, color = colors.textPrimary)
                if (check.failReason) FailReasonTag()
            }
            Text(value, style = LearnRunTheme.typography.bodySmall, color = colors.textStrong)
            note?.let { Text(it, style = LearnRunTheme.typography.caption, color = colors.textSecondary) }
        }
    }
}

private fun checkLabel(kind: JudgeCheckKind): Int =
    when (kind) {
        JudgeCheckKind.GOAL_DISTANCE -> R.string.report_check_goal_distance
        JudgeCheckKind.GOAL_TIME -> R.string.report_check_goal_time
        JudgeCheckKind.LATE_PACE -> R.string.report_pace_collapse_label
    }

/** 판정 줄의 값과 아래 작은 줄. */
@Composable
private fun checkTexts(value: JudgeCheckValue): Pair<String, String?> {
    val time = LocalTimeFormatter.current
    return when (value) {
        JudgeCheckValue.Calculating -> {
            stringResource(R.string.report_record_calculating) to null
        }

        is JudgeCheckValue.Completed -> {
            val amount = value.distanceMeters?.let { "${kilometers(it)}km" } ?: value.durationMs?.let(time::elapsed).orEmpty()
            stringResource(R.string.report_check_completed, amount) to null
        }

        is JudgeCheckValue.DistanceShort -> {
            stringResource(R.string.report_check_distance_short, kilometers(value.actualMeters), shortKilometers(value.targetMeters)) to
                null
        }

        is JudgeCheckValue.DurationShort -> {
            stringResource(R.string.report_check_duration_short, time.elapsed(value.actualMs), minutes(value.targetMs)) to null
        }

        is JudgeCheckValue.Unmeasured -> {
            val meters = value.fixedMeters
            val text =
                if (meters != null) {
                    stringResource(R.string.report_check_unmeasured_distance, shortKilometers(meters))
                } else {
                    stringResource(R.string.report_check_unmeasured_duration, minutes(value.fixedDurationMs))
                }
            text to null
        }

        is JudgeCheckValue.TimeWithin -> {
            val target = value.targetMs
            val main =
                if (target == null) {
                    time.elapsed(value.movingMs)
                } else {
                    stringResource(R.string.report_check_time_within, time.elapsed(value.movingMs), time.elapsed(target))
                }
            main to value.overSeconds.takeIf { it > 0 }?.let { stringResource(R.string.report_check_time_over, it.toInt()) }
        }

        is JudgeCheckValue.DistanceAtLeast -> {
            stringResource(R.string.report_check_distance_at_least, kilometers(value.meters), kilometers(value.targetMeters)) to
                value.lackMeters.takeIf { it > 0 }?.let { stringResource(R.string.report_check_distance_lack, it) }
        }

        is JudgeCheckValue.LatePace -> {
            val limit = time.pace(value.limitSecPerKm)
            val minute = value.slowedAtMinute
            if (minute == null) {
                stringResource(R.string.report_check_late_kept, limit) to null
            } else {
                stringResource(R.string.report_check_late_slowed, minute, limit) to null
            }
        }
    }
}

@Composable
private fun ShortRunQuestion(
    onKeep: () -> Unit,
    onDiscard: () -> Unit,
) {
    CardTitle(stringResource(R.string.report_short_question))
    SectionBody(stringResource(R.string.report_short_question_detail))
    Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
        LearnRunKeycapButton(
            text = stringResource(R.string.report_short_discard),
            onClick = onDiscard,
            style = LearnRunKeycapStyle.SECONDARY,
            modifier = Modifier.weight(1f).testTag(ResultTestTags.SHORT_DISCARD),
        )
        LearnRunKeycapButton(
            text = stringResource(R.string.report_short_keep),
            onClick = onKeep,
            modifier = Modifier.weight(1f).testTag(ResultTestTags.SHORT_KEEP),
        )
    }
}

@Composable
private fun RouteBlock(
    state: ResultUiState.Ready,
    slots: ResultScreenSlots,
) {
    LearnRunCard(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md)) {
        LearnRunInfoCardTitle(
            title = stringResource(R.string.report_route_title),
            trailing = stringResource(R.string.report_route_distance, kilometers(state.summary.distanceMeters)),
        )
        Box(Modifier.fillMaxWidth().clip(LearnRunTheme.shapes.inset)) {
            slots.routeMap(state.route, Modifier.fillMaxWidth())
        }
    }
}

/** 페이스 흐름 카드. 한 줄 요약과 판정 그래프. 선 이름과 읽는 법은 i 버튼 설명 창에 있다. */
@Composable
private fun PaceFlowBlock(
    state: ResultUiState.Ready,
    onInfo: (() -> Unit)?,
) {
    val model = state.paceFlow ?: return
    LearnRunCard(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
        LearnRunInfoCardTitle(title = stringResource(R.string.report_pace_flow_title), onInfo = onInfo)
        state.paceFlowLine?.let { line ->
            Text(paceFlowText(line), style = LearnRunTheme.typography.body, color = LearnRunTheme.colors.textPrimary)
        }
        PaceFlowChart(model)
    }
}

@Composable
private fun paceFlowText(line: PaceFlowLine): String =
    when (line.kind) {
        PaceFlowLine.Kind.AVERAGE -> stringResource(R.string.report_flow_average, LocalTimeFormatter.current.pace(line.paceSecPerKm))
        PaceFlowLine.Kind.KEPT -> stringResource(R.string.report_flow_kept, line.percent ?: 0)
        PaceFlowLine.Kind.LATE_SLOWED -> stringResource(R.string.report_flow_late)
        PaceFlowLine.Kind.DISTANCE_SHORT -> stringResource(R.string.report_flow_distance_short)
        PaceFlowLine.Kind.TIME_OVER -> stringResource(R.string.report_flow_time_over)
    }

/**
 * 피로도 카드. 워치를 찬 러닝은 008 문구와 심박수·케이던스 그래프, 워치 없이 달린 러닝은 워치 안내만 보인다(2026-11-16).
 */
@Composable
private fun FatigueBlock(
    state: ResultUiState.Ready,
    onInfo: () -> Unit,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val vitals = state.vitals
    LearnRunCard(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        LearnRunInfoCardTitle(title = stringResource(R.string.report_fatigue_title), onInfo = onInfo)
        if (vitals == null) {
            Text(
                stringResource(R.string.report_fatigue_watch_needed),
                style = LearnRunTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
            return@LearnRunCard
        }
        fatigueText(state.fatigue)?.let { Text(it, style = LearnRunTheme.typography.body, color = colors.textPrimary) }
        if (state.heartRateSparse) {
            LearnRunTag(text = stringResource(DesignR.string.heart_rate_sparse), tone = LearnRunTagTone.WARNING)
        }
        VitalChart(
            title = stringResource(R.string.report_vital_heart_rate),
            summary = stringResource(R.string.report_vital_heart_rate_value, vitals.heartRate.average, vitals.heartRate.max),
            series = vitals.heartRate,
            color = ChartColor.CAUTION,
            unit = stringResource(R.string.report_vital_bpm),
        )
        vitals.cadence?.let { cadence ->
            VitalChart(
                title = stringResource(R.string.report_vital_cadence),
                summary = stringResource(R.string.report_vital_cadence_value, cadence.average),
                series = cadence,
                color = ChartColor.PRIMARY,
                unit = stringResource(R.string.report_vital_spm),
            )
        }
    }
}

@Composable
private fun fatigueText(model: FatigueSectionModel?): String? =
    when (model?.state) {
        null -> null
        FatigueSectionState.NOT_EVALUATED -> model.notEvaluatedText
        FatigueSectionState.NO_SIGNAL -> model.noSignalText
        FatigueSectionState.HAS_SIGNAL -> model.firstSignal?.text
        FatigueSectionState.PENDING -> stringResource(R.string.report_fatigue_pending)
    }

@Composable
private fun VitalChart(
    title: String,
    summary: String,
    series: VitalSeries,
    color: ChartColor,
    unit: String,
) {
    val colors = LearnRunTheme.colors
    val minuteFormat = stringResource(R.string.report_vital_minute)
    Row(Modifier.fillMaxWidth().padding(top = LearnRunTheme.spacing.sm), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = LearnRunTheme.typography.label, color = colors.textPrimary, modifier = Modifier.weight(1f))
        Text(summary, style = LearnRunTheme.typography.caption, color = colors.textSecondary)
    }
    val points = remember(series) { series.points.map { (x, y) -> ChartPoint(x, y) } }
    val xMax = remember(series) { maxOf(series.points.maxOfOrNull { it.first } ?: 1.0, 1.0) }
    LineChart(
        series = listOf(LineChartSeries(title, title, points, color = color, smooth = true)),
        contentDescription = summary,
        modifier = Modifier.fillMaxWidth().height(LearnRunTheme.sizes.chartCompactHeight),
        xAxis = ChartAxis(range = ChartRange(0.0, xMax), formatter = { minuteFormat.format(it.roundToInt()) }),
        yAxis = ChartAxis(formatter = { "${it.roundToInt()} $unit" }),
        showMarkers = false,
        describePoints = false,
    )
}

@Composable
private fun SummaryBlock(summary: ResultSummary) {
    val time = LocalTimeFormatter.current
    val notMeasured = stringResource(R.string.report_summary_not_measured)
    LearnRunCard(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.lg)) {
        CardTitle(stringResource(R.string.report_summary_title))
        Row {
            StatCell(
                numberWithUnit(stringResource(R.string.report_summary_distance_value, kilometers(summary.distanceMeters))),
                stringResource(R.string.report_summary_distance),
            )
            StatCell(AnnotatedString(time.elapsed(summary.movingMs)), stringResource(R.string.report_summary_moving_time))
            StatCell(
                summary.averagePaceSecPerKm?.let { numberWithUnit(stringResource(R.string.report_summary_pace_value, time.pace(it))) }
                    ?: AnnotatedString(notMeasured),
                stringResource(R.string.report_summary_pace),
            )
        }
        Row {
            StatCell(
                summary.cadenceSpm?.let { numberWithUnit(stringResource(R.string.report_summary_cadence_value, it)) }
                    ?: AnnotatedString(notMeasured),
                stringResource(R.string.report_summary_cadence),
            )
            StatCell(
                AnnotatedString(summary.stepCount?.let { String.format(Locale.KOREA, "%,d", it) } ?: notMeasured),
                stringResource(R.string.report_summary_steps),
            )
            StatCell(
                summary.caloriesKcal?.let { numberWithUnit(stringResource(R.string.report_summary_calories_value, it)) }
                    ?: AnnotatedString(notMeasured),
                stringResource(R.string.report_summary_calories),
            )
        }
    }
}

/** 고칠 점·다음 러닝 제안·코치 한마디를 카드 하나에 모은다. 블록은 따로 둬서 순서와 빠짐을 그대로 지킨다. */
@Composable
private fun CoachCard(
    state: ResultUiState.Ready,
    onAiFeedbackHelpful: () -> Unit,
    aiFeedbackConsentNotice: (@Composable () -> Unit)?,
    modifier: Modifier,
) {
    // 실력 측정은 고칠 점·다음 러닝 제안 없이 AI 피드백만 둔다(009 US7).
    val improvement = state.hero?.kind != RunKind.ASSESSMENT
    val aiState = state.aiFeedback?.state
    val consentNotice = aiFeedbackConsentNotice.takeIf { aiState == AiFeedbackState.CONSENT_OFF }
    val aiFeedback = aiState == AiFeedbackState.WAITING || aiState == AiFeedbackState.READY
    // 그릴 블록이 하나도 없으면 빈 카드를 두지 않는다(T157).
    if (!improvement && state.recommendation == null && consentNotice == null && !aiFeedback) return
    LearnRunCard(modifier = modifier.testTag(ResultTestTags.COACH), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xl)) {
        if (improvement) Block(ResultBlock.IMPROVEMENT) { ImprovementBlock(state.improvement) }
        state.recommendation?.let { line ->
            Block(ResultBlock.RECOMMENDATION) { RecommendationBlock(line) }
        }
        consentNotice?.let { notice -> Block(ResultBlock.AI_FEEDBACK) { notice() } }
        if (aiFeedback) {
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

/** 추천 문구(FR-021). 004에는 아무것도 넘기지 않는다. */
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

/** i 버튼 설명 창. 계산 방식은 카드 본문 대신 여기서만 설명한다(2026-11-16). */
@Composable
private fun InfoSheet(
    topic: ResultInfo,
    state: ResultUiState.Ready,
    onDismiss: () -> Unit,
) {
    val (title, items) =
        when (topic) {
            ResultInfo.VERDICT -> R.string.report_info_verdict_title to INFO_VERDICT
            ResultInfo.PACE_FLOW -> R.string.report_info_pace_flow_title to INFO_PACE_FLOW
            ResultInfo.FATIGUE -> R.string.report_info_fatigue_title to INFO_FATIGUE
            ResultInfo.ASSESSMENT -> R.string.report_info_assessment_title to INFO_ASSESSMENT
        }
    LearnRunInfoSheet(
        title = stringResource(title),
        items = items.map { stringResource(it) },
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(ResultTestTags.info(topic)),
        header = state.paceFlow?.takeIf { topic == ResultInfo.PACE_FLOW }?.let { model -> { PaceFlowLegend(model) } },
    )
}

private val INFO_VERDICT =
    listOf(
        R.string.report_info_verdict_1,
        R.string.report_info_verdict_2,
        R.string.report_info_verdict_3,
        R.string.report_info_verdict_4,
        R.string.report_info_verdict_5,
    )

private val INFO_PACE_FLOW =
    listOf(
        R.string.report_info_pace_flow_1,
        R.string.report_info_pace_flow_2,
        R.string.report_info_pace_flow_3,
        R.string.report_info_pace_flow_4,
    )

private val INFO_ASSESSMENT =
    listOf(
        R.string.report_info_assessment_1,
        R.string.report_info_assessment_2,
        R.string.report_info_assessment_3,
        R.string.report_info_assessment_4,
    )

private val INFO_FATIGUE =
    listOf(
        R.string.report_info_fatigue_1,
        R.string.report_info_fatigue_2,
        R.string.report_info_fatigue_3,
        R.string.report_info_fatigue_4,
        R.string.report_info_fatigue_5,
    )

private val STARTED_AT_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("M월 d일 EEEE · a h:mm", Locale.KOREAN)

private fun kilometers(meters: Double): String = String.format(Locale.KOREA, "%.2f", meters / METERS_PER_KM)

// "3km", "4.2km"처럼 목표 거리는 쓸데없는 0을 붙이지 않는다.
private fun shortKilometers(meters: Double?): String {
    if (meters == null) return "목표"
    val km = meters / METERS_PER_KM
    return if (km == Math.floor(km)) km.toInt().toString() else String.format(Locale.KOREA, "%.1f", km)
}

private fun minutes(ms: Long?): Int = ((ms ?: 0L) / MS_PER_MINUTE).toInt()

private const val PERCENT = 100f

private const val MS_PER_MINUTE = 60_000L
