package com.learnrun.feature.onboarding.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunSettingsCard
import com.learnrun.core.designsystem.component.LearnRunSettingsRow
import com.learnrun.core.designsystem.component.LearnRunTextLink
import com.learnrun.core.designsystem.component.diorama.SettingsObject
import com.learnrun.core.designsystem.component.diorama.SettingsObjectKind
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.GoalChangeValue
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.feature.onboarding.R
import com.learnrun.feature.onboarding.frequency.FrequencyStepper
import com.learnrun.feature.onboarding.frequency.StepperTags
import com.learnrun.feature.onboarding.goal.GoalActions
import com.learnrun.feature.onboarding.goal.GoalEditor
import com.learnrun.feature.onboarding.goal.kmText
import com.learnrun.feature.onboarding.goal.label
import java.time.LocalDate
import com.learnrun.core.designsystem.R as DesignR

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
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.screenHorizontal)
                .padding(top = spacing.xl, bottom = spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(spacing.section),
    ) {
        Text(
            text = stringResource(R.string.settings_goal_title),
            style = LearnRunTheme.typography.headline,
            color = colors.textPrimary,
            modifier = Modifier.padding(horizontal = spacing.xs).semantics { heading() },
        )
        SettingsObject(kind = stopwatchOf(profile), modifier = Modifier.align(Alignment.CenterHorizontally))
        Notice(if (state.hasStage) R.string.settings_goal_notice_reserve else R.string.settings_goal_notice_immediate)
        LearnRunSettingsCard {
            CurrentValue(
                label = stringResource(R.string.settings_goal_axis),
                value = profile.axis?.let { stringResource(it.label()) } ?: stringResource(R.string.settings_goal_none),
                tag = GoalSettingsTestTags.AXIS,
                divider = false,
            )
            CurrentValue(label = stringResource(R.string.settings_goal_value), value = goalText(profile), tag = GoalSettingsTestTags.VALUE)
            CurrentValue(
                label = stringResource(R.string.settings_goal_weekly_frequency),
                value =
                    profile.weeklyFrequency?.let { stringResource(R.string.settings_goal_weekly_frequency_value, it) }
                        ?: stringResource(R.string.settings_goal_none),
                tag = GoalSettingsTestTags.WEEKLY_FREQUENCY,
            )
        }
        if (state.pending.isNotEmpty()) {
            PendingChanges(state.pending, enabled = !state.saving, onCancel = onCancel)
        }
        SectionCard(title = stringResource(R.string.settings_goal_edit)) {
            GoalEditor(state.goal, goalActions, state.recordSuggestionMs, onUseSuggestion)
        }
        SectionCard(title = stringResource(R.string.settings_goal_weekly_frequency)) {
            FrequencyStepper(
                count = state.weeklyFrequency,
                canDecrease = state.canDecrease,
                canIncrease = state.canIncrease,
                onDecrease = onDecrease,
                onIncrease = onIncrease,
                tags = GoalSettingsTestTags.stepper,
            )
        }
        state.saved?.let { saved ->
            Text(
                text =
                    when (saved) {
                        GoalSettingsSaved.Applied -> stringResource(R.string.settings_goal_saved_applied)
                        GoalSettingsSaved.Unchanged -> stringResource(R.string.settings_goal_unchanged)
                        is GoalSettingsSaved.Reserved -> stringResource(R.string.settings_goal_saved_reserved, dateText(saved.effectiveOn))
                    },
                style = LearnRunTheme.typography.label,
                color = colors.successText,
                modifier = Modifier.padding(horizontal = spacing.xs).testTag(GoalSettingsTestTags.SAVED),
            )
        }
        if (state.saveFailed) {
            Text(
                text = stringResource(R.string.onboarding_save_failed),
                style = LearnRunTheme.typography.label,
                color = colors.cautionText,
                modifier = Modifier.padding(horizontal = spacing.xs).testTag(GoalSettingsTestTags.ERROR),
            )
        }
        LearnRunKeycapButton(
            text = stringResource(R.string.settings_goal_save),
            onClick = goalActions.submit,
            enabled = !state.saving,
            modifier = Modifier.padding(top = spacing.sm).testTag(GoalSettingsTestTags.SAVE),
        )
    }
}

/** 원본 `.note.info`. 언제 적용되는지 알리는 옅은 파랑 안내. */
@Composable
private fun Notice(
    @StringRes text: Int,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(LearnRunTheme.shapes.inset)
                .background(colors.surfaceTint)
                .padding(horizontal = spacing.section, vertical = spacing.md),
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(DesignR.drawable.ic_lucide_clock),
            contentDescription = null,
            tint = colors.primaryText,
            modifier = Modifier.size(LearnRunTheme.sizes.icon),
        )
        Text(
            text = stringResource(text),
            style = LearnRunTheme.typography.bodySmall,
            color = colors.primaryText,
            modifier = Modifier.testTag(GoalSettingsTestTags.NOTICE),
        )
    }
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    LearnRunCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md)) {
            Text(text = title, style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary)
            content()
        }
    }
}

@Composable
private fun PendingChanges(
    pending: List<GoalChangeReservation>,
    enabled: Boolean,
    onCancel: (Id) -> Unit,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    LearnRunCard(Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.settings_goal_pending_title),
            style = LearnRunTheme.typography.title,
            color = colors.textPrimary,
        )
        pending.forEachIndexed { index, reservation ->
            if (index > 0) HorizontalDivider(color = colors.line)
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = spacing.xs),
                horizontalArrangement = Arrangement.spacedBy(spacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier =
                        Modifier
                            .weight(1f)
                            .semantics(mergeDescendants = true) {}
                            .testTag(GoalSettingsTestTags.pending(reservation.id)),
                    verticalArrangement = Arrangement.spacedBy(spacing.xxs),
                ) {
                    Text(text = changeText(reservation.newValue), style = LearnRunTheme.typography.body, color = colors.textPrimary)
                    Text(
                        text = stringResource(R.string.settings_goal_pending_effective, dateText(reservation.effectiveOn)),
                        style = LearnRunTheme.typography.caption,
                        color = colors.textSecondary,
                    )
                }
                LearnRunTextLink(
                    text = stringResource(R.string.settings_goal_cancel),
                    onClick = { onCancel(reservation.id) },
                    enabled = enabled,
                    color = colors.cautionText,
                    modifier = Modifier.testTag(GoalSettingsTestTags.cancel(reservation.id)),
                )
            }
        }
    }
}

// 지금 값 한 줄. 테스트가 줄 전체 글자를 읽도록 이름과 값을 한 노드로 합친다.
@Composable
private fun CurrentValue(
    label: String,
    value: String,
    tag: String,
    divider: Boolean = true,
) {
    LearnRunSettingsRow(
        title = label,
        value = value,
        valueColor = LearnRunTheme.colors.textPrimary,
        divider = divider,
        modifier = Modifier.semantics(mergeDescendants = true) {}.testTag(tag),
    )
}

/** 머리 소품 스톱워치. 시간 목표는 분을, 거리·기록 목표는 거리를 띄운다. */
@Composable
private fun stopwatchOf(profile: UserProfile): SettingsObjectKind.Stopwatch {
    val minutes = stringResource(R.string.settings_goal_unit_minutes)
    val km = stringResource(R.string.settings_goal_unit_km)
    return when (profile.axis) {
        Axis.DURATION -> {
            SettingsObjectKind.Stopwatch(
                profile.goal
                    ?.durationMs
                    ?.let { (it / 60_000).toString() }
                    .orEmpty(),
                minutes,
            )
        }

        Axis.DISTANCE -> {
            SettingsObjectKind.Stopwatch(
                profile.goal
                    ?.distanceMeters
                    ?.let(::kmText)
                    .orEmpty(),
                km,
            )
        }

        Axis.RECORD -> {
            SettingsObjectKind.Stopwatch(profile.targetDistanceMeters?.let(::kmText).orEmpty(), km)
        }

        Axis.WEIGHT, null -> {
            SettingsObjectKind.Stopwatch("", "")
        }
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
