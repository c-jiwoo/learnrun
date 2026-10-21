package com.learnrun.feature.onboarding.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunPrimaryButton
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.GoalChangeValue
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.feature.onboarding.OnboardingDimens
import com.learnrun.feature.onboarding.R
import com.learnrun.feature.onboarding.frequency.FrequencyStepper
import com.learnrun.feature.onboarding.frequency.StepperTags
import com.learnrun.feature.onboarding.goal.GoalActions
import com.learnrun.feature.onboarding.goal.GoalEditor
import com.learnrun.feature.onboarding.goal.kmText
import com.learnrun.feature.onboarding.goal.label
import java.time.LocalDate

object GoalSettingsTestTags {
    const val AXIS = "settings_goal_axis"
    const val VALUE = "settings_goal_value"
    const val WEEKLY_FREQUENCY = "settings_goal_weekly_frequency"
    const val NOTICE = "settings_goal_notice"
    const val SAVE = "settings_goal_save"
    const val SAVED = "settings_goal_saved"
    const val ERROR = "settings_goal_error"

    val stepper = StepperTags("settings_goal_minus", "settings_goal_count", "settings_goal_plus")

    fun pending(id: Id) = "settings_goal_pending_$id"

    fun cancel(id: Id) = "settings_goal_cancel_$id"
}

/** 설정 "목표·주간 빈도"(T044·T078). 지금 값과 대기 예약을 보여 주고, 목표·주간 빈도를 바꾸거나 예약을 취소한다. */
@Composable
fun GoalSettingsRoute(viewModel: GoalSettingsViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (!state.loaded) return
    GoalSettingsScreen(
        state = state,
        goalActions =
            GoalActions(
                selectAxis = viewModel::selectAxis,
                changeDuration = viewModel::changeDuration,
                changeDistance = viewModel::changeDistance,
                choosePreset = viewModel::choosePreset,
                changeRecordMinutes = viewModel::changeRecordMinutes,
                changeRecordSeconds = viewModel::changeRecordSeconds,
                submit = viewModel::submit,
            ),
        onUseSuggestion = viewModel::useRecordSuggestion,
        onDecrease = viewModel::decrease,
        onIncrease = viewModel::increase,
        onCancel = viewModel::cancel,
    )
}

@Composable
fun GoalSettingsScreen(
    state: GoalSettingsUiState,
    goalActions: GoalActions,
    onUseSuggestion: () -> Unit,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
    onCancel: (Id) -> Unit,
    modifier: Modifier = Modifier,
) {
    val profile = state.snapshot?.profile ?: return
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(OnboardingDimens.screenPadding),
        verticalArrangement = Arrangement.spacedBy(OnboardingDimens.sectionGap),
    ) {
        Text(
            text = stringResource(R.string.settings_goal_title),
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
        )
        Item(
            label = stringResource(R.string.settings_goal_axis),
            value = profile.axis?.let { stringResource(it.label()) } ?: stringResource(R.string.settings_goal_none),
            tag = GoalSettingsTestTags.AXIS,
        )
        Item(label = stringResource(R.string.settings_goal_value), value = goalText(profile), tag = GoalSettingsTestTags.VALUE)
        Item(
            label = stringResource(R.string.settings_goal_weekly_frequency),
            value =
                profile.weeklyFrequency?.let { stringResource(R.string.settings_goal_weekly_frequency_value, it) }
                    ?: stringResource(R.string.settings_goal_none),
            tag = GoalSettingsTestTags.WEEKLY_FREQUENCY,
        )
        Text(
            text =
                stringResource(
                    if (state.hasStage) R.string.settings_goal_notice_reserve else R.string.settings_goal_notice_immediate,
                ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag(GoalSettingsTestTags.NOTICE),
        )
        if (state.pending.isNotEmpty()) {
            PendingChanges(state.pending, enabled = !state.saving, onCancel = onCancel)
        }
        HorizontalDivider()
        Text(text = stringResource(R.string.settings_goal_edit), style = MaterialTheme.typography.titleMedium)
        GoalEditor(state.goal, goalActions, state.recordSuggestionMs, onUseSuggestion)
        Text(text = stringResource(R.string.settings_goal_weekly_frequency), style = MaterialTheme.typography.titleSmall)
        FrequencyStepper(
            count = state.weeklyFrequency,
            canDecrease = state.canDecrease,
            canIncrease = state.canIncrease,
            onDecrease = onDecrease,
            onIncrease = onIncrease,
            tags = GoalSettingsTestTags.stepper,
        )
        state.saved?.let { saved ->
            Text(
                text =
                    when (saved) {
                        GoalSettingsSaved.Applied -> stringResource(R.string.settings_goal_saved_applied)
                        GoalSettingsSaved.Unchanged -> stringResource(R.string.settings_goal_unchanged)
                        is GoalSettingsSaved.Reserved -> stringResource(R.string.settings_goal_saved_reserved, dateText(saved.effectiveOn))
                    },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.testTag(GoalSettingsTestTags.SAVED),
            )
        }
        if (state.saveFailed) {
            Text(
                text = stringResource(R.string.onboarding_save_failed),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag(GoalSettingsTestTags.ERROR),
            )
        }
        LearnRunPrimaryButton(
            text = stringResource(R.string.settings_goal_save),
            onClick = goalActions.submit,
            enabled = !state.saving,
            modifier = Modifier.testTag(GoalSettingsTestTags.SAVE),
        )
    }
}

@Composable
private fun PendingChanges(
    pending: List<GoalChangeReservation>,
    enabled: Boolean,
    onCancel: (Id) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(OnboardingDimens.itemGap)) {
        Text(text = stringResource(R.string.settings_goal_pending_title), style = MaterialTheme.typography.titleSmall)
        pending.forEach { reservation ->
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(
                    modifier =
                        Modifier
                            .weight(
                                1f,
                            ).semantics(mergeDescendants = true) {}
                            .testTag(GoalSettingsTestTags.pending(reservation.id)),
                ) {
                    Text(text = changeText(reservation.newValue), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = stringResource(R.string.settings_goal_pending_effective, dateText(reservation.effectiveOn)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(
                    onClick = { onCancel(reservation.id) },
                    enabled = enabled,
                    modifier = Modifier.testTag(GoalSettingsTestTags.cancel(reservation.id)),
                ) { Text(stringResource(R.string.settings_goal_cancel)) }
            }
        }
    }
}

@Composable
private fun Item(
    label: String,
    value: String,
    tag: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(OnboardingDimens.itemGap)) {
        Text(text = label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text = value, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.testTag(tag))
    }
}

@Composable
private fun changeText(value: GoalChangeValue): String =
    when (value) {
        is GoalChangeValue.AxisValue -> {
            stringResource(
                R.string.settings_goal_pending_item,
                stringResource(R.string.settings_goal_axis),
                stringResource(value.axis.label()),
            )
        }

        is GoalChangeValue.GoalValue -> {
            val distance = if (value.goal.axis == Axis.RECORD) value.goal.distanceMeters else null
            stringResource(
                R.string.settings_goal_pending_item,
                stringResource(R.string.settings_goal_value),
                goalText(value.goal.axis, value.goal, distance),
            )
        }

        is GoalChangeValue.WeeklyFrequency -> {
            stringResource(
                R.string.settings_goal_pending_item,
                stringResource(R.string.settings_goal_weekly_frequency),
                stringResource(R.string.settings_goal_weekly_frequency_value, value.count),
            )
        }
    }

@Composable
private fun dateText(date: LocalDate): String = stringResource(R.string.settings_goal_date, date.monthValue, date.dayOfMonth)

@Composable
private fun goalText(profile: UserProfile): String = goalText(profile.axis, profile.goal, profile.targetDistanceMeters)

@Composable
private fun goalText(
    axis: Axis?,
    goal: Goal?,
    targetDistanceMeters: Double?,
): String {
    val none = stringResource(R.string.settings_goal_none)
    return when (axis) {
        Axis.DURATION -> {
            goal?.durationMs?.let { stringResource(R.string.settings_goal_minutes, it / 60_000) } ?: none
        }

        Axis.DISTANCE -> {
            goal?.distanceMeters?.let { stringResource(R.string.onboarding_goal_preset_km, kmText(it)) } ?: none
        }

        Axis.RECORD -> {
            val distance = targetDistanceMeters?.let { stringResource(R.string.onboarding_goal_preset_km, kmText(it)) } ?: none
            val seconds = goal?.targetTimeMs?.div(1_000)
            if (seconds == null) {
                stringResource(R.string.settings_goal_record_without_time, distance)
            } else {
                stringResource(R.string.settings_goal_record, distance, seconds / 60, seconds % 60)
            }
        }

        Axis.WEIGHT, null -> {
            none
        }
    }
}
