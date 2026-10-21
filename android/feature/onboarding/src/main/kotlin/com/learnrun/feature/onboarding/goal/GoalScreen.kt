package com.learnrun.feature.onboarding.goal

import androidx.annotation.StringRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunPrimaryButton
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.onboarding.GoalChangePlanner
import com.learnrun.core.domain.onboarding.GoalValidationCode
import com.learnrun.core.domain.onboarding.OnboardingRules
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.feature.onboarding.OnboardingDimens
import com.learnrun.feature.onboarding.OnboardingOption
import com.learnrun.feature.onboarding.R

object GoalTestTags {
    const val DURATION_INPUT = "onboarding_goal_duration"
    const val DISTANCE_INPUT = "onboarding_goal_distance"
    const val RECORD_MINUTES = "onboarding_goal_record_minutes"
    const val RECORD_SECONDS = "onboarding_goal_record_seconds"
    const val NEXT = "onboarding_goal_next"
    const val ERROR = "onboarding_goal_error"
    const val RECORD_SUGGESTION = "onboarding_goal_record_suggestion"

    fun axis(axis: Axis) = "onboarding_goal_axis_${axis.name}"

    fun preset(meters: Double) = "onboarding_goal_preset_${kmText(meters)}"
}

/** "어떤 목표로 달릴까요?" 단계(T042). 저장을 마치면 [onNext]로 주간 빈도로 넘어간다. */
@Composable
fun GoalRoute(
    viewModel: GoalViewModel,
    onNext: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) {
        viewModel.savedSteps.collect { if (it == OnboardingStep.GOAL) onNext() }
    }
    GoalScreen(
        state = state,
        actions =
            GoalActions(
                selectAxis = viewModel::selectAxis,
                changeDuration = viewModel::changeDuration,
                changeDistance = viewModel::changeDistance,
                choosePreset = viewModel::choosePreset,
                changeRecordMinutes = viewModel::changeRecordMinutes,
                changeRecordSeconds = viewModel::changeRecordSeconds,
                submit = viewModel::submit,
            ),
    )
}

class GoalActions(
    val selectAxis: (Axis) -> Unit,
    val changeDuration: (String) -> Unit,
    val changeDistance: (String) -> Unit,
    val choosePreset: (Double) -> Unit,
    val changeRecordMinutes: (String) -> Unit,
    val changeRecordSeconds: (String) -> Unit,
    val submit: () -> Unit,
)

@Composable
fun GoalScreen(
    state: GoalUiState,
    actions: GoalActions,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(OnboardingDimens.screenPadding),
        verticalArrangement = Arrangement.spacedBy(OnboardingDimens.sectionGap),
    ) {
        Text(
            text = stringResource(R.string.onboarding_goal_title),
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
        )
        GoalEditor(state, actions)
        if (state.saveFailed) {
            Text(
                text = stringResource(R.string.onboarding_save_failed),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        LearnRunPrimaryButton(
            text = stringResource(R.string.onboarding_next),
            onClick = actions.submit,
            enabled = state.loaded && !state.saving,
            modifier = Modifier.testTag(GoalTestTags.NEXT),
        )
    }
}

/**
 * 축 선택과 축별 목표 입력, 첫 번째 위반 문구. 온보딩 목표 단계와 설정(US5)이 같이 쓴다.
 * [recordSuggestionMs]가 있으면 기록 줄이기 목표 기록 칸 아래에 예상 기록 추천을 보여 주고, 고르면 [onUseSuggestion]을 부른다.
 */
@Composable
internal fun GoalEditor(
    state: GoalUiState,
    actions: GoalActions,
    recordSuggestionMs: Long? = null,
    onUseSuggestion: () -> Unit = {},
) {
    Column(modifier = Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(OnboardingDimens.itemGap)) {
        GoalViewModel.RUNNING_AXES.forEach { axis ->
            OnboardingOption(
                text = stringResource(axis.label()),
                selected = state.axis == axis,
                onClick = { actions.selectAxis(axis) },
                enabled = state.loaded,
                modifier = Modifier.testTag(GoalTestTags.axis(axis)),
            )
        }
    }
    when (state.axis) {
        Axis.DURATION -> {
            DurationInput(state, actions)
        }

        Axis.DISTANCE -> {
            DistanceInput(state, actions, required = false)
        }

        Axis.RECORD -> {
            DistanceInput(state, actions, required = true)
            RecordTimeInput(state, actions, recordSuggestionMs, onUseSuggestion)
        }

        Axis.WEIGHT, null -> {
            Unit
        }
    }
    state.violations.firstOrNull()?.let {
        Text(
            text = stringResource(errorText(it.code)),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag(GoalTestTags.ERROR),
        )
    }
}

@Composable
private fun DurationInput(
    state: GoalUiState,
    actions: GoalActions,
) {
    NumberField(
        value = state.durationMinutes,
        onChange = actions.changeDuration,
        label = R.string.onboarding_goal_duration_label,
        hint = R.string.onboarding_goal_duration_hint,
        tag = GoalTestTags.DURATION_INPUT,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun DistanceInput(
    state: GoalUiState,
    actions: GoalActions,
    required: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(OnboardingDimens.itemGap),
    ) {
        OnboardingRules.DISTANCE_PRESETS_METERS.forEach { meters ->
            FilterChip(
                selected = state.distanceKm == kmText(meters),
                onClick = { actions.choosePreset(meters) },
                label = { Text(presetLabel(meters)) },
                modifier = Modifier.testTag(GoalTestTags.preset(meters)),
            )
        }
    }
    NumberField(
        value = state.distanceKm,
        onChange = actions.changeDistance,
        label = R.string.onboarding_goal_distance_label,
        hint = if (required) R.string.onboarding_goal_distance_hint_required else R.string.onboarding_goal_distance_hint,
        tag = GoalTestTags.DISTANCE_INPUT,
        decimal = true,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun RecordTimeInput(
    state: GoalUiState,
    actions: GoalActions,
    suggestionMs: Long?,
    onUseSuggestion: () -> Unit,
) {
    Text(text = stringResource(R.string.onboarding_goal_record_label), style = MaterialTheme.typography.titleSmall)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OnboardingDimens.itemGap)) {
        NumberField(
            value = state.recordMinutes,
            onChange = actions.changeRecordMinutes,
            label = R.string.onboarding_goal_record_minutes,
            tag = GoalTestTags.RECORD_MINUTES,
            modifier = Modifier.weight(1f),
        )
        Text(text = ":", style = MaterialTheme.typography.titleLarge)
        NumberField(
            value = state.recordSeconds,
            onChange = actions.changeRecordSeconds,
            label = R.string.onboarding_goal_record_seconds,
            tag = GoalTestTags.RECORD_SECONDS,
            modifier = Modifier.weight(1f),
        )
    }
    Text(
        text = stringResource(R.string.onboarding_goal_record_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    suggestionMs?.let { ms ->
        val seconds = ms / 1_000
        AssistChip(
            onClick = onUseSuggestion,
            label = { Text(stringResource(R.string.settings_goal_record_suggestion, seconds / 60, seconds % 60)) },
            modifier = Modifier.testTag(GoalTestTags.RECORD_SUGGESTION),
        )
    }
}

@Composable
private fun NumberField(
    value: String,
    onChange: (String) -> Unit,
    @StringRes label: Int,
    tag: String,
    modifier: Modifier = Modifier,
    @StringRes hint: Int? = null,
    decimal: Boolean = false,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        supportingText = hint?.let { { Text(stringResource(it)) } },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
        modifier = modifier.testTag(tag),
    )
}

@Composable
private fun presetLabel(meters: Double): String =
    when (meters) {
        21_097.5 -> stringResource(R.string.onboarding_goal_preset_half)
        42_195.0 -> stringResource(R.string.onboarding_goal_preset_full)
        else -> stringResource(R.string.onboarding_goal_preset_km, kmText(meters))
    }

@StringRes
internal fun Axis.label(): Int =
    when (this) {
        Axis.DURATION -> R.string.onboarding_goal_axis_duration
        Axis.DISTANCE -> R.string.onboarding_goal_axis_distance
        Axis.RECORD -> R.string.onboarding_goal_axis_record
        Axis.WEIGHT -> R.string.onboarding_goal_axis_weight
    }

@StringRes
private fun errorText(code: String): Int =
    when (code) {
        GoalValidationCode.DURATION_OUT_OF_RANGE -> R.string.onboarding_goal_error_duration_range
        GoalValidationCode.DURATION_STEP_MISMATCH -> R.string.onboarding_goal_error_duration_step
        GoalValidationCode.DISTANCE_OUT_OF_RANGE -> R.string.onboarding_goal_error_distance_range
        GoalValidationCode.DISTANCE_STEP_MISMATCH -> R.string.onboarding_goal_error_distance_step
        GoalValidationCode.TARGET_DISTANCE_REQUIRED -> R.string.onboarding_goal_error_target_distance
        GoalValidationCode.TARGET_TIME_OUT_OF_RANGE -> R.string.onboarding_goal_error_target_time
        GoalChangePlanner.GOAL_REQUIRED_WITH_STAGE -> R.string.settings_goal_error_goal_required
        else -> R.string.onboarding_save_failed
    }
