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
import com.learnrun.core.designsystem.component.JourneyGoalOption
import com.learnrun.core.designsystem.component.JourneyGoalPicker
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
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.stage.JourneyPreview
import com.learnrun.feature.stage.R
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
        onFinalChange = viewModel::onFinalChange,
        onSelectIntermediate = viewModel::onSelectIntermediate,
        onStart = viewModel::onStart,
        onRetry = viewModel::load,
        modifier = modifier,
    )
}

/**
 * 다음 목표 정하기(004 FR-039·FR-040, 시안 없음). 고정값·최종 목표 입력, 1단계·여정 목표·단계 수 미리보기,
 * 30단계로 못 닿을 때의 중간 목표 선택(`JourneyGoalPicker`, 003 측정 결과 화면과 같은 UI), 아래 "시작" 키를 둔다.
 */
@Composable
fun NextGoalScreen(
    state: NextGoalUiState,
    onBack: () -> Unit,
    onReassess: () -> Unit,
    onAxisChange: (Axis) -> Unit,
    onFixedChange: (String) -> Unit,
    onFinalChange: (String) -> Unit,
    onSelectIntermediate: (Int) -> Unit,
    onStart: () -> Unit,
    onRetry: () -> Unit,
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
        Text(stringResource(R.string.next_goal_intro), color = colors.textStrong, style = LearnRunTheme.typography.body)
        if (state.remeasured) {
            LearnRunSettingsNote(
                text = AnnotatedString(stringResource(R.string.next_goal_remeasured)),
                icon = DesignR.drawable.ic_lucide_timer,
                modifier = Modifier.testTag("next_goal_remeasured"),
            )
        } else if (state.longBreak) {
            LongBreakNote(onReassess)
        }
        GoalInputs(state, onAxisChange, onFixedChange, onFinalChange)
        state.error?.let { ErrorNote(it, onRetry) }
        state.shownPreview?.let { PreviewCard(it) }
        val preview = state.preview
        val selected = state.selectedIntermediate
        if (preview != null && preview.intermediateOptions.isNotEmpty() && selected != null) {
            JourneyGoalPicker(
                title = stringResource(R.string.next_goal_intermediate_title),
                description =
                    stringResource(
                        R.string.next_goal_intermediate_body,
                        stageGoalText(preview.finalTarget ?: preview.fixedGoal, preview.kind),
                    ),
                options = preview.intermediateOptions.map { JourneyGoalOption(stageGoalText(it, preview.kind)) },
                selectedIndex = selected,
                onSelect = onSelectIntermediate,
                modifier = Modifier.testTag("next_goal_intermediate"),
                optionModifier = { Modifier.testTag("next_goal_intermediate_$it") },
            )
        }
    }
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
    onFinalChange: (String) -> Unit,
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
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.testTag("next_goal_fixed"),
        )
        val recommended = state.shownPreview?.recommendedFinalTarget
        LearnRunTextField(
            value = state.finalText,
            onValueChange = onFinalChange,
            label = stringResource(if (duration) R.string.next_goal_final_distance else R.string.next_goal_final_record),
            suffix = stringResource(R.string.next_goal_unit_km).takeIf { duration },
            placeholder =
                if (duration) {
                    recommended?.distanceMeters?.let { fixedGoalText(Goal(Axis.DISTANCE, distanceMeters = it)) }
                } else {
                    stringResource(R.string.next_goal_final_placeholder_record)
                },
            errorText =
                stringResource(
                    if (duration) R.string.next_goal_final_invalid_distance else R.string.next_goal_final_invalid_record,
                ).takeIf { state.inputError == NextGoalInputError.FINAL_INVALID },
            keyboardOptions = KeyboardOptions(keyboardType = if (duration) KeyboardType.Decimal else KeyboardType.Text),
            modifier = Modifier.testTag("next_goal_final"),
        )
        Text(
            text =
                recommended?.let { stringResource(R.string.next_goal_preview_recommended, stageGoalText(it)) }
                    ?: stringResource(R.string.next_goal_final_optional),
            color = LearnRunTheme.colors.textSecondary,
            style = LearnRunTheme.typography.caption,
        )
    }
}

/** 1단계·여정 목표·단계 수 미리보기. 중간 목표를 골랐으면 그 값으로 다시 푼 값이다. */
@Composable
private fun PreviewCard(preview: JourneyPreview) {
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
            PreviewRow(
                stringResource(if (preview.intermediateGoal) R.string.next_goal_preview_intermediate else R.string.next_goal_preview_goal),
                stageGoalText(preview.journeyGoal, preview.kind),
                "next_goal_preview_goal",
            )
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
            listOf(4_500.0, 4_800.0, 5_000.0).map { Goal(Axis.DURATION, durationMs = fixed, distanceMeters = it) }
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
    NextGoalPreviewFrame(NextGoalUiState(loading = false, fixedText = "30", finalText = "5.5", preview = preview, shownPreview = preview))
}

@Preview(name = "중간 목표 고르기", widthDp = 390, heightDp = 1400)
@Composable
private fun NextGoalIntermediatePreview() {
    val preview = previewJourney(intermediate = true)
    NextGoalPreviewFrame(
        NextGoalUiState(
            loading = false,
            fixedText = "30",
            finalText = "6",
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
        NextGoalUiState(loading = false, fixedText = "30", finalText = "", preview = preview, shownPreview = preview, longBreak = true),
    )
}

@Preview(name = "범위 밖 목표", widthDp = 390, heightDp = 900)
@Composable
private fun NextGoalOutOfRangePreview() {
    NextGoalPreviewFrame(NextGoalUiState(loading = false, fixedText = "200", error = NextGoalError.OUT_OF_RANGE))
}
