package com.learnrun.feature.stage.nextgoal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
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
import com.learnrun.core.designsystem.component.LearnRunNoteTone
import com.learnrun.core.designsystem.component.LearnRunSegmentOption
import com.learnrun.core.designsystem.component.LearnRunSegmented
import com.learnrun.core.designsystem.component.LearnRunSettingsNote
import com.learnrun.core.designsystem.component.LearnRunSettingsPage
import com.learnrun.core.designsystem.component.LearnRunTextField
import com.learnrun.core.designsystem.component.LearnRunTextLink
import com.learnrun.core.designsystem.format.topicParticle
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.input.InputFilters
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.onboarding.OnboardingRules
import com.learnrun.core.domain.stage.JourneyGoalRange
import com.learnrun.core.domain.stage.JourneyGoalSteps
import com.learnrun.core.domain.stage.JourneyGoalUnit
import com.learnrun.core.domain.stage.JourneyPreview
import com.learnrun.feature.stage.R
import com.learnrun.feature.stage.distanceText
import com.learnrun.feature.stage.durationText
import com.learnrun.feature.stage.fixedGoalText
import com.learnrun.feature.stage.journeyKindText
import com.learnrun.feature.stage.stageGoalText
import com.learnrun.core.designsystem.R as DesignR

/**
 * 다음 목표 정하기 화면 진입점. "시작"으로 새 여정을 만들면 [onStarted]로 홈에 돌아간다.
 * 긴 휴식이면 [onReassess]로 003 실력 재기를 먼저 안내한다(FR-040).
 */
@Composable
fun NextGoalRoute(
    viewModel: NextGoalViewModel,
    onBack: () -> Unit,
    onReassess: () -> Unit,
    onStarted: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.started) { if (state.started) onStarted() }
    NextGoalScreen(
        state = state,
        onBack = onBack,
        onReassess = onReassess,
        onAxisChange = viewModel::onAxisChange,
        onFixedChange = viewModel::onFixedChange,
        onSelectIntermediate = viewModel::onSelectIntermediate,
        onStart = viewModel::onStart,
        onRetry = viewModel::load,
        onDirectGoalChange = viewModel::onDirectGoalChange,
        onStepGoal = viewModel::onStepGoal,
        modifier = modifier,
    )
}

/**
 * 다음 목표 정하기(004 FR-039·FR-040, 시안 없음). 고정값 입력(시간 고정·거리 고정), 1단계·여정 목표·단계 수 미리보기,
 * 여정 목표 선택(`JourneyGoalPicker`, 003 측정 결과 화면과 같은 UI), 아래 "시작" 키를 둔다. 최종 목표 입력 칸은 없다(T189).
 * 늘리기·줄이기는 "내 목표" 후보 하나(버티기 뒤 프로필 최종 목표가 닿으면 그 값, 아니면 닿을 수 있는 가장 어려운 값)와 범위 안 직접 입력을
 * 늘 보인다. 늘리기·줄이기 여정을 끝냈으면 첫 안내 자리에 "목표를 이뤘어요! 새 목표를 정해요"를 쓴다(FR-010·FR-039, 2026-11-09).
 * 버티기는 30단계로 못 닿을 때만 이정표 후보를 보인다.
 */
@Composable
fun NextGoalScreen(
    state: NextGoalUiState,
    onBack: () -> Unit,
    onReassess: () -> Unit,
    onAxisChange: (Axis) -> Unit,
    onFixedChange: (String) -> Unit,
    onSelectIntermediate: (Int) -> Unit,
    onStart: () -> Unit,
    onRetry: () -> Unit,
    onDirectGoalChange: (String) -> Unit = {},
    onStepGoal: (Goal) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    LearnRunSettingsPage(
        title = stringResource(R.string.next_goal_title),
        onBack = onBack,
        backContentDescription = stringResource(R.string.next_goal_back),
        modifier = modifier.testTag("next_goal"),
        backButtonModifier = Modifier.testTag("next_goal_back"),
        bottomBar = {
            LearnRunKeycapButton(
                text = stringResource(R.string.next_goal_start),
                onClick = onStart,
                enabled = state.canStart,
                modifier = Modifier.fillMaxWidth().testTag("next_goal_start"),
            )
        },
    ) {
        Text(
            stringResource(if (state.goalAchieved) R.string.next_goal_achieved_title else R.string.next_goal_intro),
            color = colors.textStrong,
            style = LearnRunTheme.typography.body,
            modifier = Modifier.testTag("next_goal_intro"),
        )
        if (state.remeasured) {
            LearnRunSettingsNote(
                text = AnnotatedString(stringResource(R.string.next_goal_remeasured)),
                icon = DesignR.drawable.ic_lucide_timer,
                modifier = Modifier.testTag("next_goal_remeasured"),
            )
        } else if (state.longBreak) {
            LongBreakNote(onReassess)
        }
        GoalInputs(state, onAxisChange, onFixedChange)
        state.error?.let { ErrorNote(it, onRetry) }
        val preview = state.preview
        val selected = state.selectedIntermediate
        val pickerPreview = preview?.takeIf { it.showsGoalPicker && selected != null }
        // "내 목표" 조절기가 보이면 여정 목표 줄은 조절기 값과 같아 미리보기에서 뺀다(2026-11-16).
        state.shownPreview?.let { PreviewCard(it, showGoal = pickerPreview?.let(::goalSteps) == null) }
        if (pickerPreview != null && selected != null) {
            GoalPicker(state, pickerPreview, selected, onSelectIntermediate, onDirectGoalChange, onStepGoal)
        }
    }
}

/**
 * 여정 목표 선택. 늘리기·줄이기는 "내 목표" 제목에 후보 하나를 두고, 버티기 뒤 넘겨받은 프로필 최종 목표가 닿지 않으면
 * 그 값을 넣은 경고 한 줄("넣은 목표 40분은 이번 여정에서 닿기 어려워요")을 둔다. 버티기는 중간 목표 제목·설명을 쓴다.
 * 범위가 있으면 직접 입력 칸을 붙인다.
 */
@Composable
private fun GoalPicker(
    state: NextGoalUiState,
    preview: JourneyPreview,
    selected: Int,
    onSelect: (Int) -> Unit,
    onDirectGoalChange: (String) -> Unit,
    onStepGoal: (Goal) -> Unit,
) {
    val hold = preview.kind == JourneyKind.HOLD
    val range = preview.goalInputRange
    val steps = goalSteps(preview)
    JourneyGoalPicker(
        title =
            stringResource(
                if (hold) R.string.next_goal_intermediate_title else R.string.next_goal_my_goal_title,
            ),
        description =
            if (hold) {
                stageGoalText(preview.finalTarget ?: preview.fixedGoal, preview.kind).let {
                    stringResource(R.string.next_goal_intermediate_body, it, topicParticle(it))
                }
            } else {
                null
            },
        notice = unreachableNotice(preview).takeIf { !hold && finalTargetUnreachable(preview) },
        options = preview.intermediateOptions.map { JourneyGoalOption(stageGoalText(it, preview.kind)) },
        selectedIndex = selected,
        onSelect = onSelect,
        directInput = range?.takeIf { steps == null }?.let { directInput(state, it, onDirectGoalChange) },
        stepper = steps?.let { stepper(it, state.shownPreview?.journeyGoal, onStepGoal) },
        modifier = Modifier.testTag("next_goal_intermediate"),
        optionModifier = { Modifier.testTag("next_goal_intermediate_$it") },
        inputModifier = Modifier.testTag("next_goal_direct"),
    )
}

/** 늘리기·줄이기 +/− 조절기(T192). 지금 값은 고른 여정 목표로 다시 푼 미리보기의 여정 목표다. */
@Composable
private fun stepper(
    steps: JourneyGoalSteps,
    current: Goal?,
    onStepGoal: (Goal) -> Unit,
): JourneyGoalStepper {
    val index = steps.indexOf(current).takeIf { it >= 0 } ?: steps.startIndex
    val goal = steps.values[index]
    val reduce = steps.kind == JourneyKind.REDUCE
    return JourneyGoalStepper(
        value = stepValueText(goal, reduce),
        prefix =
            if (reduce) {
                goal.distanceMeters?.let { stringResource(R.string.next_goal_step_distance, distanceText(it)) }
            } else {
                goal.durationMs?.let { stringResource(R.string.next_goal_step_duration, durationText(it)) }
            },
        easyEnd = stepValueText(steps.easiest, reduce),
        hardEnd = stepValueText(steps.hardest, reduce),
        // 넣은 목표가 닿을 때만 "내 목표" 표시를 둔다(2026-11-16).
        tag = if (steps.ownGoal) JourneyGoalStepTag.MY_GOAL else null,
        showTag = index == steps.startIndex,
        canEasier = index > 0,
        canHarder = index < steps.values.lastIndex,
        onEasier = { steps.values.getOrNull(index - 1)?.let(onStepGoal) },
        onHarder = { steps.values.getOrNull(index + 1)?.let(onStepGoal) },
        testTagPrefix = "next_goal_step",
    )
}

@Composable
private fun stepValueText(
    goal: Goal,
    reduce: Boolean,
): String = if (reduce) durationText(goal.targetTimeMs ?: 0) else distanceText(goal.distanceMeters ?: 0.0)

/** 닿지 않는 최종 목표 경고. 넣은 값과 조사를 맞춘다(예: "넣은 목표 40분은", "넣은 목표 8km는"). */
@Composable
private fun unreachableNotice(preview: JourneyPreview): String? {
    val final = preview.finalTarget ?: return null
    val value =
        when (preview.kind) {
            JourneyKind.EXTEND -> final.distanceMeters?.let { distanceText(it) }
            else -> final.targetTimeMs?.let { durationText(it) }
        } ?: return null
    return stringResource(R.string.next_goal_unreachable_notice, value, topicParticle(value))
}

@Composable
private fun directInput(
    state: NextGoalUiState,
    range: JourneyGoalRange,
    onDirectGoalChange: (String) -> Unit,
): JourneyGoalDirectInput {
    val (low, high) = directRangeTexts(range)
    val minutes = range.unit == JourneyGoalUnit.MINUTE
    return JourneyGoalDirectInput(
        value = state.directText,
        onValueChange = onDirectGoalChange,
        unit = if (minutes) JourneyGoalInputUnit.MINUTES else JourneyGoalInputUnit.KILOMETERS,
        rangeText = stringResource(if (minutes) R.string.next_goal_direct_range_minutes else R.string.next_goal_direct_range_km, low, high),
        label = stringResource(R.string.next_goal_direct_label),
        errorText =
            state.directError?.let {
                stringResource(
                    when (it) {
                        NextGoalDirectError.INVALID -> R.string.next_goal_direct_invalid
                        NextGoalDirectError.OUT_OF_RANGE -> R.string.next_goal_direct_out_of_range
                    },
                )
            },
    )
}

/** 긴 휴식 안내와 003 실력 재기 키(FR-040). 푸시 알림은 보내지 않고 이 화면 안에서만 안내한다. */
@Composable
private fun LongBreakNote(onReassess: () -> Unit) {
    LearnRunSettingsNote(
        title = stringResource(R.string.next_goal_long_break_title),
        text = AnnotatedString(stringResource(R.string.next_goal_long_break_body)),
        icon = DesignR.drawable.ic_lucide_timer,
        tone = LearnRunNoteTone.WARNING,
        modifier = Modifier.testTag("next_goal_long_break"),
        extra = {
            LearnRunKeycapButton(
                text = stringResource(R.string.next_goal_reassess),
                onClick = onReassess,
                style = LearnRunKeycapStyle.SECONDARY,
                compact = true,
                modifier = Modifier.testTag("next_goal_reassess"),
            )
        },
    )
}

@Composable
private fun GoalInputs(
    state: NextGoalUiState,
    onAxisChange: (Axis) -> Unit,
    onFixedChange: (String) -> Unit,
) {
    val duration = state.axis == Axis.DURATION
    Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md)) {
        LearnRunSegmented(
            options =
                listOf(
                    LearnRunSegmentOption(stringResource(R.string.next_goal_axis_duration), testTag = "next_goal_axis_duration"),
                    LearnRunSegmentOption(stringResource(R.string.next_goal_axis_distance), testTag = "next_goal_axis_distance"),
                ),
            selectedIndex = if (duration) 0 else 1,
            onSelect = { onAxisChange(if (it == 0) Axis.DURATION else Axis.DISTANCE) },
        )
        LearnRunTextField(
            value = state.fixedText,
            onValueChange = onFixedChange,
            label = stringResource(if (duration) R.string.next_goal_fixed_duration else R.string.next_goal_fixed_distance),
            suffix = stringResource(if (duration) R.string.next_goal_unit_minutes else R.string.next_goal_unit_km),
            errorText =
                stringResource(R.string.next_goal_fixed_invalid).takeIf { state.inputError == NextGoalInputError.FIXED_INVALID },
            // 입력 순간 범위를 막는다(019 FR-001). 시간 120분, 거리 42.195km(소수 넷째 자리, 하프 21.0975)까지다.
            inputFilter = if (duration) FIXED_MINUTES_FILTER else FIXED_KM_FILTER,
            keyboardOptions = KeyboardOptions(keyboardType = if (duration) KeyboardType.Number else KeyboardType.Decimal),
            modifier = Modifier.testTag("next_goal_fixed"),
        )
    }
}

/** 스테이지 1·여정 목표·스테이지 수 미리보기. 중간 목표를 골랐으면 그 값으로 다시 푼 값이다. [showGoal]이 아니면 여정 목표 줄을 뺀다. */
@Composable
private fun PreviewCard(
    preview: JourneyPreview,
    showGoal: Boolean = true,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    LearnRunCard(Modifier.fillMaxWidth().testTag("next_goal_preview")) {
        Text(
            stringResource(R.string.next_goal_preview_title),
            color = colors.textPrimary,
            style = LearnRunTheme.typography.headline,
            modifier = Modifier.semantics { heading() },
        )
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
            PreviewRow(
                stringResource(R.string.next_goal_preview_journey),
                stringResource(R.string.next_goal_preview_journey_value, journeyKindText(preview.kind), fixedGoalText(preview.fixedGoal)),
                "next_goal_preview_kind",
            )
            PreviewRow(
                stringResource(R.string.next_goal_preview_first),
                stageGoalText(preview.firstStageGoal, preview.kind),
                "next_goal_preview_first",
            )
            if (showGoal) {
                PreviewRow(
                    stringResource(
                        if (preview.intermediateGoal) R.string.next_goal_preview_intermediate else R.string.next_goal_preview_goal,
                    ),
                    stageGoalText(preview.journeyGoal, preview.kind),
                    "next_goal_preview_goal",
                )
            }
            PreviewRow(
                stringResource(R.string.next_goal_preview_stages),
                stringResource(R.string.next_goal_preview_stage_count, preview.maxStageNumber),
                "next_goal_preview_stages",
            )
        }
    }
}

@Composable
private fun PreviewRow(
    label: String,
    value: String,
    tag: String,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = LearnRunTheme.colors.textSecondary, style = LearnRunTheme.typography.bodySmall)
        Text(value, color = LearnRunTheme.colors.textPrimary, style = LearnRunTheme.typography.title, modifier = Modifier.testTag(tag))
    }
}

@Composable
private fun ErrorNote(
    error: NextGoalError,
    onRetry: () -> Unit,
) {
    LearnRunSettingsNote(
        text =
            AnnotatedString(
                stringResource(
                    when (error) {
                        NextGoalError.OUT_OF_RANGE -> R.string.next_goal_error_range
                        NextGoalError.NOT_AWAITING -> R.string.next_goal_error_not_awaiting
                        NextGoalError.FAILED -> R.string.next_goal_error_failed
                    },
                ),
            ),
        icon = DesignR.drawable.ic_lucide_info,
        tone = LearnRunNoteTone.WARNING,
        modifier = Modifier.testTag("next_goal_error"),
        extra =
            if (error == NextGoalError.FAILED) {
                { LearnRunTextLink(stringResource(R.string.next_goal_retry), onRetry, Modifier.testTag("next_goal_retry")) }
            } else {
                null
            },
    )
}

// ---- 미리보기 ----

internal fun previewJourney(intermediate: Boolean = false): JourneyPreview {
    val fixed = 1_800_000L
    val options =
        if (intermediate) {
            listOf(Goal(Axis.DURATION, durationMs = fixed, distanceMeters = 5_000.0))
        } else {
            emptyList()
        }
    return JourneyPreview(
        kind = JourneyKind.EXTEND,
        axis = Axis.DURATION,
        fixedDurationMs = fixed,
        targetDistanceMeters = null,
        finalTarget = Goal(Axis.DURATION, durationMs = fixed, distanceMeters = if (intermediate) 6_000.0 else 5_500.0),
        firstStageGoal = Goal(Axis.DURATION, durationMs = fixed, distanceMeters = 4_030.0),
        firstPaceRange = PaceRange(fastSecPerKm = 430.0, slowSecPerKm = 460.0),
        journeyGoal = Goal(Axis.DURATION, durationMs = fixed, distanceMeters = if (intermediate) 5_000.0 else 5_500.0),
        maxStageNumber = if (intermediate) 30 else 17,
        startVdot = null,
        firstGap = 0.0,
        holdReason = null,
        reachableGoal = options.lastOrNull(),
        intermediateOptions = options,
        defaultIntermediate = options.lastOrNull(),
        recommendedFinalTarget = null,
        ruleVersion = "stage-2.0.0",
        goalInputRange =
            options.lastOrNull()?.let {
                JourneyGoalRange(
                    easiest = Goal(Axis.DURATION, durationMs = fixed, distanceMeters = 4_100.0),
                    hardest = it,
                    unit = JourneyGoalUnit.TENTH_KM,
                )
            },
    )
}

@Composable
private fun NextGoalPreviewFrame(state: NextGoalUiState) {
    LearnRunTheme(darkTheme = false) {
        NextGoalScreen(state, {}, {}, {}, {}, {}, {}, {}, {})
    }
}

@Preview(name = "기본값 · 늘리기 30분", widthDp = 390, heightDp = 1100)
@Composable
private fun NextGoalDefaultPreview() {
    val preview = previewJourney()
    NextGoalPreviewFrame(NextGoalUiState(loading = false, fixedText = "30", preview = preview, shownPreview = preview))
}

@Preview(name = "목표를 이뤘어요 · 후보 하나와 직접 입력", widthDp = 390, heightDp = 1400)
@Composable
private fun NextGoalAchievedPreview() {
    val preview = previewJourney(intermediate = true).copy(finalTarget = null)
    NextGoalPreviewFrame(
        NextGoalUiState(
            loading = false,
            fixedText = "30",
            preview = preview,
            shownPreview = preview,
            selectedIntermediate = 0,
            finishedKind = JourneyKind.EXTEND,
        ),
    )
}

@Preview(name = "직접 입력 · 범위 밖", widthDp = 390, heightDp = 1400)
@Composable
private fun NextGoalDirectErrorPreview() {
    val preview = previewJourney(intermediate = true)
    NextGoalPreviewFrame(
        NextGoalUiState(
            loading = false,
            fixedText = "30",
            preview = preview,
            shownPreview = preview,
            selectedIntermediate = -1,
            directText = "5.5",
            directError = NextGoalDirectError.OUT_OF_RANGE,
        ),
    )
}

@Preview(name = "넣은 목표가 닿지 않음", widthDp = 390, heightDp = 1400)
@Composable
private fun NextGoalIntermediatePreview() {
    val preview = previewJourney(intermediate = true)
    NextGoalPreviewFrame(
        NextGoalUiState(
            loading = false,
            fixedText = "30",
            preview = preview,
            shownPreview = preview,
            selectedIntermediate = preview.intermediateOptions.lastIndex,
        ),
    )
}

@Preview(name = "긴 휴식 · 실력 다시 재기 안내", widthDp = 390, heightDp = 1100)
@Composable
private fun NextGoalLongBreakPreview() {
    val preview = previewJourney()
    NextGoalPreviewFrame(
        NextGoalUiState(loading = false, fixedText = "30", preview = preview, shownPreview = preview, longBreak = true),
    )
}

@Preview(name = "범위 밖 목표", widthDp = 390, heightDp = 900)
@Composable
private fun NextGoalOutOfRangePreview() {
    NextGoalPreviewFrame(NextGoalUiState(loading = false, fixedText = "200", error = NextGoalError.OUT_OF_RANGE))
}

private val FIXED_MINUTES_FILTER = InputFilters.intRange(OnboardingRules.DURATION_MINUTES.last)
private val FIXED_KM_FILTER = InputFilters.decimalRange(OnboardingRules.DISTANCE_RANGE_METERS.endInclusive / 1_000.0, 4)
