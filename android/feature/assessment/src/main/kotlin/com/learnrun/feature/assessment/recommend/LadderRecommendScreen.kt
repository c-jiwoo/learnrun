package com.learnrun.feature.assessment.recommend

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.JourneyGoalDirectInput
import com.learnrun.core.designsystem.component.JourneyGoalInputUnit
import com.learnrun.core.designsystem.component.JourneyGoalOption
import com.learnrun.core.designsystem.component.JourneyGoalPicker
import com.learnrun.core.designsystem.component.JourneyGoalStepTag
import com.learnrun.core.designsystem.component.JourneyGoalStepper
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.component.LearnRunTag
import com.learnrun.core.designsystem.component.diorama.CityIslandScene
import com.learnrun.core.designsystem.component.diorama.CityIslandSceneKind
import com.learnrun.core.designsystem.component.diorama.ZoneEmblem
import com.learnrun.core.designsystem.component.enterUp
import com.learnrun.core.designsystem.component.floating
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.format.topicParticle
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.designsystem.theme.LearnRunZones
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.stage.JourneyGoalSteps
import com.learnrun.core.domain.stage.JourneyGoalUnit
import com.learnrun.feature.assessment.AssessmentDioramaFrame
import com.learnrun.feature.assessment.AssessmentFormat
import com.learnrun.feature.assessment.AssessmentNote
import com.learnrun.feature.assessment.AssessmentStepBar
import com.learnrun.feature.assessment.FIRST_STAGE
import com.learnrun.feature.assessment.R
import com.learnrun.feature.assessment.SceneGlow
import com.learnrun.feature.assessment.assessmentTopBarGap
import com.learnrun.feature.assessment.durationText
import com.learnrun.feature.assessment.firstZoneSky
import com.learnrun.feature.assessment.goalText
import com.learnrun.feature.assessment.journeyGoalText
import com.learnrun.feature.assessment.journeyKindText
import com.learnrun.feature.assessment.sceneGlow
import kotlinx.coroutines.delay

object LadderRecommendTestTags {
    const val START = "assessment_recommend_start"
    const val KEEP = "assessment_recommend_keep"
    const val INTERMEDIATE = "assessment_recommend_intermediate"
    const val INTERMEDIATE_INPUT = "assessment_recommend_intermediate_input"
    const val GOAL_STEP = "assessment_recommend_goal_step"
    const val GOAL_RELATION = "assessment_recommend_goal_relation"

    fun intermediateOption(index: Int) = "assessment_recommend_intermediate_$index"
}

/** 제안 화면 route. 고르면 [onDone]으로 스테이지 홈에 돌아간다. [onBack]이 있으면 왼쪽 위 뒤로 키를 보인다. */
@Composable
fun LadderRecommendRoute(
    viewModel: LadderRecommendViewModel,
    onDone: () -> Unit,
    onBack: (() -> Unit)? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val done by viewModel.done.collectAsStateWithLifecycle()
    LaunchedEffect(done) { if (done) onDone() }
    LadderRecommendScreen(
        state = state,
        onStart = viewModel::onStart,
        onSelectIntermediate = viewModel::onSelectIntermediate,
        onKeepCurrent = viewModel::onKeepCurrent,
        onBack = onBack,
        onDirectInputChange = viewModel::onDirectInputChange,
        onStepGoal = viewModel::onStepGoal,
    )
}

@Composable
fun LadderRecommendScreen(
    state: LadderRecommendUiState,
    onStart: () -> Unit,
    modifier: Modifier = Modifier,
    onSelectIntermediate: (Goal) -> Unit = {},
    onKeepCurrent: () -> Unit = {},
    onBack: (() -> Unit)? = null,
    onDirectInputChange: (String) -> Unit = {},
    onStepGoal: (Goal) -> Unit = {},
) {
    when (state) {
        LadderRecommendUiState.Loading -> {
            Box(
                modifier = modifier.fillMaxSize().background(LearnRunTheme.colors.screen),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = LearnRunTheme.colors.primaryText)
            }
        }

        LadderRecommendUiState.Unavailable -> {
            Box(modifier = modifier.fillMaxSize().background(LearnRunTheme.colors.screen)) {
                Text(
                    text = stringResource(R.string.assessment_recommend_unavailable),
                    modifier = Modifier.padding(LearnRunTheme.spacing.xl),
                    style = LearnRunTheme.typography.body,
                    color = LearnRunTheme.colors.textPrimary,
                )
            }
        }

        is LadderRecommendUiState.Ready -> {
            Proposal(state, onStart, onSelectIntermediate, onDirectInputChange, onStepGoal, onKeepCurrent, onBack, modifier)
        }
    }
}

@Composable
private fun Proposal(
    state: LadderRecommendUiState.Ready,
    onStart: () -> Unit,
    onSelectIntermediate: (Goal) -> Unit,
    onDirectInputChange: (String) -> Unit,
    onStepGoal: (Goal) -> Unit,
    onKeepCurrent: () -> Unit,
    onBack: (() -> Unit)?,
    modifier: Modifier,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val zones = LearnRunTheme.zones
    AssessmentDioramaFrame(
        background = firstZoneSky(),
        modifier = modifier,
        bottom = {
            // "시작" 하나로 여정을 정한다. "조금 쉽게"·"지금 스테이지 유지"는 2026-11-06에 없앴다(FR-015).
            LearnRunKeycapButton(
                text =
                    stringResource(
                        if (state.reassessment) R.string.assessment_recommend_reassess_default else R.string.assessment_recommend_default,
                    ),
                onClick = onStart,
                // 직접 넣은 여정 목표가 범위 밖이면 시작하지 않는다(FR-024).
                enabled = state.canStart,
                modifier = Modifier.testTag(LadderRecommendTestTags.START),
            )
            // 재측정 새 여정 제안은 받지 않고 지금 여정을 이어 갈 수 있다(FR-019, US3 AS5).
            if (state.reassessment) {
                LearnRunKeycapButton(
                    text = stringResource(R.string.assessment_recommend_keep),
                    onClick = onKeepCurrent,
                    style = LearnRunKeycapStyle.SECONDARY,
                    enabled = !state.choosing,
                    modifier = Modifier.testTag(LadderRecommendTestTags.KEEP),
                )
            }
        },
    ) {
        SceneHeader(
            onBack = onBack,
            nodeLabel = stringResource(R.string.assessment_recommend_start_here),
            eyebrow =
                stringResource(
                    if (state.reassessment) R.string.assessment_recommend_reassess_eyebrow else R.string.assessment_recommend_eyebrow,
                ),
            title =
                if (state.reassessment) {
                    stringResource(R.string.assessment_recommend_reassess_title)
                } else {
                    stringResource(R.string.assessment_recommend_start_title, zones.forStage(FIRST_STAGE).name, FIRST_STAGE)
                },
            trailingTag =
                zones.all.getOrNull((FIRST_STAGE - 1) / LearnRunZones.STAGES_PER_ZONE + 1)?.let {
                    stringResource(R.string.assessment_recommend_next_zone, it.name)
                },
        )
        StageCard(
            eyebrow =
                AnnotatedText(
                    state.kind?.let { stringResource(R.string.assessment_recommend_first_goal_kind, journeyKindText(it)) }
                        ?: stringResource(R.string.assessment_recommend_first_goal),
                ),
            goal = state.firstGoal,
            state = state,
            reason = state.reason,
        )
        IntermediatePicker(state, onSelectIntermediate, onDirectInputChange, onStepGoal)
        if (state.reassessment) {
            // 1.6.0부터 새 여정은 "새 여정 시작"을 누르면 바로 1단계부터다. 다음 러닝부터 적용하는 예약은 없다(FR-019·020).
            AssessmentNote(modifier = Modifier.padding(horizontal = spacing.screenHorizontal).padding(top = spacing.lg)) {
                Text(
                    text = stringResource(R.string.assessment_recommend_apply, applyText(state)),
                    style = LearnRunTheme.typography.label,
                    color = colors.textPrimary,
                )
                Text(
                    text = stringResource(R.string.assessment_recommend_reassess_note),
                    style = LearnRunTheme.typography.caption,
                    color = colors.textStrong,
                )
            }
        }
        FailedNote(state)
    }
}

/** 섬 장면 위에 뒤로 키·진행 막대, 제목, 오른쪽 위 태그([trailingTag]) 또는 제목 아래 태그([leadingTag])를 겹친다. */
@Composable
private fun SceneHeader(
    onBack: (() -> Unit)?,
    nodeLabel: String,
    eyebrow: String,
    title: String,
    trailingTag: String? = null,
    leadingTag: String? = null,
) {
    val spacing = LearnRunTheme.spacing
    val colors = LearnRunTheme.colors
    // 제목은 뒤로 키 줄 아래 lg만큼 띄운다(원본 top 108).
    val titleTop = assessmentTopBarGap() + LearnRunTheme.sizes.roundButton + spacing.lg
    Box(Modifier.fillMaxWidth().sceneGlow(colors.surface, START_GLOW)) {
        // 원본처럼 안개 태그는 섬 장면 뒤에 깔려 구름에 조금 가린다.
        if (leadingTag != null) {
            LearnRunTag(
                text = leadingTag,
                modifier =
                    Modifier
                        .padding(
                            start = spacing.xxl,
                            top = titleTop + LearnRunTheme.sizes.choiceTile + spacing.xl + spacing.xxl,
                        ).enterUp(),
            )
        }
        // 섬 장면은 장식이다. 출발 단계는 아래 카드가 글로 전한다.
        CityIslandScene(
            kind = if (leadingTag != null) CityIslandSceneKind.START_FOGGED else CityIslandSceneKind.START,
            fullSky = true,
            nodeLabel = nodeLabel,
            modifier = Modifier.fillMaxWidth().floating(),
        )
        AssessmentStepBar(onBack = onBack)
        Column(
            modifier = Modifier.padding(start = spacing.xxl, top = titleTop).enterUp(),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            Text(text = eyebrow, style = LearnRunTheme.typography.labelSmall, color = colors.textStrong)
            Text(text = title, style = LearnRunTheme.typography.headlineLarge, color = colors.textPrimary)
        }
        if (trailingTag != null) {
            LearnRunTag(
                text = trailingTag,
                modifier = Modifier.align(Alignment.TopEnd).padding(end = spacing.lg, top = titleTop - spacing.xxs),
            )
        }
    }
}

// 섬 왼쪽 구름 둘레 하늘에 번지는 빛.
private val START_GLOW = SceneGlow(centerX = 0.3f, centerY = 0.48f, radius = 0.6f, squash = 0.45f, alpha = 0.55f)

/** 카드 머리 한 줄. [struck]이 있으면 그 부분에 취소선을 긋는다(기본 16분 대신 14분). */
private class AnnotatedText(
    val text: String,
    val struck: String? = null,
)

/** 출발 단계 카드: 지형 엠블럼, 단계·목표 한 줄, 편한 페이스 범위(가운데 값), 이유. */
@Composable
private fun StageCard(
    eyebrow: AnnotatedText,
    goal: Goal,
    state: LadderRecommendUiState.Ready,
    reason: String,
) {
    val time = LocalTimeFormatter.current
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    // 여정 종류가 있으면 004 홈과 같은 단계 목표 글을 쓴다. 여정 종류가 없는 이전 제안만 축별 글로 남는다.
    val goalLine =
        state.kind?.let { journeyGoalText(goal, it) }
            ?: stringResource(
                if (goal.axis == Axis.DURATION) R.string.assessment_goal_duration_line else R.string.assessment_goal_distance_line,
                goalText(goal),
            )
    LearnRunCard(
        modifier =
            Modifier
                .padding(horizontal = spacing.screenHorizontal)
                .fillMaxWidth()
                .enterUp(LearnRunTheme.motion.staggerMillis),
        contentPadding =
            PaddingValues(start = spacing.cardPadding, end = spacing.cardPadding, top = spacing.cardPadding, bottom = spacing.xxl),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.md), verticalAlignment = Alignment.CenterVertically) {
            ZoneEmblem(zone = (FIRST_STAGE - 1) / LearnRunZones.STAGES_PER_ZONE, size = LearnRunTheme.sizes.iconTile)
            Column(modifier = Modifier.weight(1f)) {
                val label =
                    buildAnnotatedString {
                        val at = eyebrow.struck?.let { eyebrow.text.indexOf(it) } ?: -1
                        if (at < 0 || eyebrow.struck == null) {
                            append(eyebrow.text)
                        } else {
                            append(eyebrow.text.substring(0, at))
                            withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { append(eyebrow.struck) }
                            append(eyebrow.text.substring(at + eyebrow.struck.length))
                        }
                    }
                Text(text = label, style = LearnRunTheme.typography.labelSmall, color = colors.textSecondary)
                Text(
                    text = stringResource(R.string.assessment_stage_goal, FIRST_STAGE, goalLine),
                    style = LearnRunTheme.typography.title,
                    color = colors.textPrimary,
                )
            }
        }
        Spacer(Modifier.height(spacing.section))
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(LearnRunTheme.shapes.inset)
                    .background(colors.surfaceTint)
                    .padding(horizontal = spacing.section, vertical = spacing.sm),
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.assessment_recommend_pace_label),
                    style = LearnRunTheme.typography.labelSmall,
                    color = colors.textStrong,
                )
                Text(
                    text =
                        stringResource(
                            R.string.assessment_recommend_pace_middle,
                            time.pace((state.pace.fastSecPerKm + state.pace.slowSecPerKm) / 2),
                        ),
                    style = LearnRunTheme.typography.caption,
                    color = colors.textSecondary,
                )
            }
            Text(
                text =
                    stringResource(
                        R.string.assessment_recommend_pace_range,
                        time.pace(state.pace.fastSecPerKm),
                        time.pace(state.pace.slowSecPerKm),
                    ),
                style = LearnRunTheme.typography.numberCard,
                color = colors.primaryText,
            )
        }
        Spacer(Modifier.height(spacing.section))
        Text(text = reason, style = LearnRunTheme.typography.bodySmall, color = colors.textStrong)
    }
}

/**
 * 이번 여정 목표 선택(FR-024, 2026-11-09).
 *
 * - 늘리기·줄이기: 늘 "내 목표"로 후보 하나(넣은 목표가 닿으면 그 값, 아니면 닿을 수 있는 가장 어려운 값)를 골라 두고 직접 입력을 둔다.
 *   넣은 목표가 닿지 않으면 경고 한 줄을 보인다(US2 AS11·AS12).
 * - 버티기: 30단계로 고정값에 못 닿을 때만 이정표를 고르고 기본은 가장 어려운 값이다(US2 AS10). 범위가 있으면 직접 입력도 둔다.
 *
 * 직접 입력을 쓰는 중이면 후보 선택을 푼다(`selectedIndex = -1`).
 */
@Composable
private fun IntermediatePicker(
    state: LadderRecommendUiState.Ready,
    onSelect: (Goal) -> Unit,
    onDirectInputChange: (String) -> Unit,
    onStepGoal: (Goal) -> Unit,
) {
    val kind = state.kind ?: return
    val options = state.intermediateOptions
    if (options.isEmpty()) return
    val steps = state.goalSteps
    if (steps != null) {
        GoalStepPicker(state, steps, onStepGoal)
        return
    }
    val selected = if (state.directInput.isNotBlank()) -1 else options.indexOf(state.selectedIntermediate)
    val hold = kind == JourneyKind.HOLD
    val finalGoal = state.finalGoal ?: options.last()
    JourneyGoalPicker(
        title =
            stringResource(
                if (hold) R.string.assessment_recommend_intermediate_title else R.string.assessment_recommend_goal_title,
            ),
        description =
            if (hold) stringResource(R.string.assessment_recommend_intermediate_body, journeyGoalText(finalGoal, kind)) else null,
        notice = if (!hold && state.unreachableNotice) unreachableNotice(kind, state.finalGoal) else null,
        options = options.map { JourneyGoalOption(journeyGoalText(it, kind)) },
        selectedIndex = selected,
        onSelect = { index -> onSelect(options[index]) },
        directInput = directInput(state, onDirectInputChange),
        modifier =
            Modifier
                .padding(horizontal = LearnRunTheme.spacing.screenHorizontal)
                .padding(top = LearnRunTheme.spacing.lg)
                .testTag(LadderRecommendTestTags.INTERMEDIATE),
        optionModifier = { Modifier.testTag(LadderRecommendTestTags.intermediateOption(it)) },
        inputModifier = Modifier.testTag(LadderRecommendTestTags.INTERMEDIATE_INPUT),
    )
}

/**
 * 늘리기·줄이기 여정 목표 +/− 조절기(T192, 004 FR-010 2026-11-10). 넣은 목표가 닿으면 "내 목표를 확인해요"와 높일 수 있는 끝 값을,
 * 못 닿으면 "이번 여정 목표를 골라요"와 경고 한 줄을, 비웠으면 같은 제목과 "고른 값이 내 목표가 돼요"를 둔다.
 */
@Composable
private fun GoalStepPicker(
    state: LadderRecommendUiState.Ready,
    steps: JourneyGoalSteps,
    onStepGoal: (Goal) -> Unit,
) {
    val kind = steps.kind
    val index = steps.indexOf(state.selectedIntermediate).takeIf { it >= 0 } ?: steps.startIndex
    val current = steps.values[index]
    val notice = if (state.unreachableNotice) unreachableNotice(kind, state.finalGoal) else null
    // +/−를 누를 때만 고른 여정 목표와 1단계 값의 관계를 잠깐 보인다. 늘 보이는 줄은 두지 않는다(S15P31E104-589, QA F39).
    var relationShown by remember { mutableIntStateOf(0) }
    var relationVisible by remember { mutableStateOf(false) }
    LaunchedEffect(relationShown) {
        if (relationShown == 0) return@LaunchedEffect
        relationVisible = true
        delay(GOAL_RELATION_HINT_MS)
        relationVisible = false
    }
    Column {
        JourneyGoalPicker(
            title =
                stringResource(
                    if (steps.ownGoal) R.string.assessment_recommend_goal_confirm_title else R.string.assessment_recommend_goal_pick_title,
                ),
            description =
                when {
                    steps.ownGoal && steps.values.size > 1 -> {
                        stringResource(R.string.assessment_recommend_goal_reachable_body, stepValueText(steps.hardest, kind))
                    }

                    steps.ownGoal -> {
                        stringResource(R.string.assessment_recommend_goal_reachable_max)
                    }

                    notice == null -> {
                        stringResource(R.string.assessment_recommend_goal_empty_body)
                    }

                    else -> {
                        null
                    }
                },
            notice = notice,
            options = emptyList(),
            selectedIndex = -1,
            onSelect = {},
            stepper =
                JourneyGoalStepper(
                    value = stepValueText(current, kind),
                    prefix = stepPrefixText(current, kind),
                    easyEnd = stepValueText(steps.easiest, kind),
                    hardEnd = stepValueText(steps.hardest, kind),
                    tag =
                        when {
                            steps.ownGoal -> JourneyGoalStepTag.MY_GOAL
                            kind == JourneyKind.REDUCE -> JourneyGoalStepTag.FASTEST
                            else -> JourneyGoalStepTag.FARTHEST
                        },
                    showTag = index == steps.startIndex,
                    canEasier = index > 0 && !state.choosing,
                    canHarder = index < steps.values.lastIndex && !state.choosing,
                    onEasier = {
                        steps.values.getOrNull(index - 1)?.let(onStepGoal)
                        relationShown += 1
                    },
                    onHarder = {
                        steps.values.getOrNull(index + 1)?.let(onStepGoal)
                        relationShown += 1
                    },
                    testTagPrefix = LadderRecommendTestTags.GOAL_STEP,
                ),
            modifier =
                Modifier
                    .padding(horizontal = LearnRunTheme.spacing.screenHorizontal)
                    .padding(top = LearnRunTheme.spacing.lg)
                    .testTag(LadderRecommendTestTags.INTERMEDIATE),
        )
        AnimatedVisibility(
            visible = relationVisible,
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = LearnRunTheme.spacing.sm),
            enter = fadeIn(LearnRunTheme.motion.enter.tween()),
            exit = fadeOut(LearnRunTheme.motion.exit.tween()),
        ) {
            journeyGoalRelation(state)?.let { relation ->
                LearnRunTag(text = relation, modifier = Modifier.testTag(LadderRecommendTestTags.GOAL_RELATION))
            }
        }
    }
}

/** 조절기를 누른 뒤 관계 안내를 보이는 시간. */
private const val GOAL_RELATION_HINT_MS = 3_000L

/**
 * 늘리기·줄이기 여정에서 지금 고른 여정 목표와 1단계 값의 관계 한 줄("최종 목표 4.2km · 스테이지 1은 3.86km부터").
 * 조절기와 같은 값을 쓰므로 +/−를 누르면 함께 바뀐다. 조절기가 없는 여정(버티기·이전 제안)은 null이다.
 */
@Composable
private fun journeyGoalRelation(state: LadderRecommendUiState.Ready): String? {
    val steps = state.goalSteps ?: return null
    val index = steps.indexOf(state.selectedIntermediate).takeIf { it >= 0 } ?: steps.startIndex
    val journeyGoal = steps.values.getOrNull(index) ?: return null
    return stringResource(
        R.string.assessment_recommend_goal_relation,
        stepValueText(journeyGoal, steps.kind),
        stepValueText(state.firstGoal, steps.kind),
    )
}

/** 조절기 큰 글 값. 늘리기는 거리("6.5km"), 줄이기는 기록("23분"). */
@Composable
private fun stepValueText(
    goal: Goal,
    kind: JourneyKind,
): String =
    if (kind == JourneyKind.REDUCE) {
        durationText(goal.targetTimeMs ?: 0)
    } else {
        AssessmentFormat.goalDistance(goal.distanceMeters ?: 0.0)
    }

/** 조절기 값 위 작은 글. 늘리기는 "30분 동안", 줄이기는 "5km를". */
@Composable
private fun stepPrefixText(
    goal: Goal,
    kind: JourneyKind,
): String? =
    if (kind == JourneyKind.REDUCE) {
        goal.distanceMeters?.let { stringResource(R.string.assessment_recommend_goal_step_distance, AssessmentFormat.goalDistance(it)) }
    } else {
        goal.durationMs?.let { stringResource(R.string.assessment_recommend_goal_step_duration, durationText(it)) }
    }

/** 닿지 않는 넣은 목표 경고. 넣은 값과 조사를 맞춘다(예: "넣은 목표 25분은", "넣은 목표 8km는", T189). */
@Composable
private fun unreachableNotice(
    kind: JourneyKind,
    finalGoal: Goal?,
): String? {
    val value =
        when (kind) {
            JourneyKind.EXTEND -> finalGoal?.distanceMeters?.let { AssessmentFormat.goalDistance(it) }
            else -> finalGoal?.targetTimeMs?.let { durationText(it) }
        } ?: return null
    return stringResource(R.string.assessment_recommend_goal_unreachable, value, topicParticle(value))
}

/** 004 범위가 있을 때 직접 입력 칸. 기록·시간은 분, 거리는 0.1km다. */
@Composable
private fun directInput(
    state: LadderRecommendUiState.Ready,
    onValueChange: (String) -> Unit,
): JourneyGoalDirectInput? {
    val range = state.goalInputRange ?: return null
    val (low, high) = JourneyGoalInputParser.bounds(range) ?: return null
    val minutes = range.unit == JourneyGoalUnit.MINUTE
    return JourneyGoalDirectInput(
        value = state.directInput,
        onValueChange = onValueChange,
        unit = if (minutes) JourneyGoalInputUnit.MINUTES else JourneyGoalInputUnit.KILOMETERS,
        rangeText =
            stringResource(
                if (minutes) R.string.assessment_recommend_goal_range_minutes else R.string.assessment_recommend_goal_range_km,
                low,
                high,
            ),
        label = stringResource(R.string.assessment_recommend_goal_input_label),
        errorText =
            when (state.directInputError) {
                JourneyGoalInputError.OUT_OF_RANGE -> stringResource(R.string.assessment_recommend_goal_error_range)
                JourneyGoalInputError.NOT_A_NUMBER -> stringResource(R.string.assessment_recommend_goal_error_number)
                null -> null
            },
    )
}

@Composable
private fun FailedNote(state: LadderRecommendUiState.Ready) {
    if (state.failed) {
        Text(
            text = stringResource(R.string.assessment_recommend_failed),
            modifier = Modifier.padding(horizontal = LearnRunTheme.spacing.xl).padding(top = LearnRunTheme.spacing.lg),
            style = LearnRunTheme.typography.bodySmall,
            color = LearnRunTheme.colors.cautionText,
        )
    }
}

@Composable
private fun applyText(state: LadderRecommendUiState.Ready): String {
    val axis =
        stringResource(
            when (state.applyAxis) {
                Axis.DURATION -> R.string.assessment_axis_duration
                Axis.DISTANCE -> R.string.assessment_axis_distance
                Axis.RECORD -> R.string.assessment_axis_record
                Axis.WEIGHT -> R.string.assessment_axis_weight
            },
        )
    // 체중 줄이기 목표(체중·기간)는 거리 사다리와 단위가 달라 축만 보여 준다.
    val goal = state.applyGoal?.takeIf { it.axis != Axis.WEIGHT }?.let { goalText(it) }
    return if (goal == null) axis else "$axis $goal"
}
