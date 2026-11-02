package com.learnrun.feature.onboarding.settings

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunChoiceChip
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunRoundIconButton
import com.learnrun.core.designsystem.component.LearnRunSettingsNote
import com.learnrun.core.designsystem.component.LearnRunSettingsPage
import com.learnrun.core.designsystem.component.LearnRunSoftIconTile
import com.learnrun.core.designsystem.component.LearnRunTextField
import com.learnrun.core.designsystem.component.LearnRunTextLink
import com.learnrun.core.designsystem.component.LearnRunToggleKey
import com.learnrun.core.designsystem.component.diorama.SettingsKey
import com.learnrun.core.designsystem.component.diorama.SettingsKeyTone
import com.learnrun.core.designsystem.component.diorama.SettingsObjectKind
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.GoalChangeValue
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.onboarding.GoalChangePlanner
import com.learnrun.core.domain.onboarding.GoalSettingsSnapshot
import com.learnrun.core.domain.onboarding.GoalValidationCode
import com.learnrun.core.domain.onboarding.GoalViolation
import com.learnrun.core.domain.onboarding.OnboardingRules
import com.learnrun.feature.onboarding.R
import com.learnrun.feature.onboarding.frequency.FrequencyStepper
import com.learnrun.feature.onboarding.frequency.StepperTags
import com.learnrun.feature.onboarding.goal.GoalActions
import com.learnrun.feature.onboarding.goal.GoalTestTags
import com.learnrun.feature.onboarding.goal.GoalUiState
import com.learnrun.feature.onboarding.goal.WeightGoalSection
import com.learnrun.feature.onboarding.goal.WeightGoalUiState
import com.learnrun.feature.onboarding.goal.kmText
import com.learnrun.feature.onboarding.goal.label
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.UUID
import com.learnrun.core.designsystem.R as DesignR

object GoalSettingsTestTags {
    const val AXIS = "settings_goal_axis"
    const val AXIS_DESCRIPTION = "settings_goal_axis_description"
    const val VALUE = "settings_goal_value"
    const val WEEKLY_FREQUENCY = "settings_goal_weekly_frequency"
    const val NOTICE = "settings_goal_notice"
    const val SAVE = "settings_goal_save"
    const val SAVED = "settings_goal_saved"
    const val ERROR = "settings_goal_error"
    const val MEASUREMENT = "settings_goal_measurement"

    val stepper = StepperTags("settings_goal_minus", "settings_goal_count", "settings_goal_plus")

    val frequencyStepper = StepperTags("settings_goal_frequency_minus", "settings_goal_frequency_count", "settings_goal_frequency_plus")

    fun axis(axis: Axis) = "settings_goal_axis_${axis.name}"

    fun pending(id: Id) = "settings_goal_pending_$id"

    fun cancel(id: Id) = "settings_goal_cancel_$id"
}

private const val MS_PER_MINUTE = 60_000L
private const val SECONDS_PER_MINUTE = 60

/** 설정 목록에서 연 행. 운동 목표 행은 목표 종류·값·실력 재기만, 주간 빈도 행은 주간 빈도와 적용 예정만 보인다. */
enum class GoalSettingsSection { GOAL, WEEKLY_FREQUENCY }

/**
 * 설정 "운동 목표"·"주간 빈도"(T044·T078). 목표는 바로 적용하고 주간 빈도는 스테이지 뒤 다음 주 월요일부터 적용되게 예약한다.
 * [section]이 null이면 두 항목을 한 화면에 모두 보인다.
 */
@Composable
fun GoalSettingsRoute(
    viewModel: GoalSettingsViewModel,
    onBack: (() -> Unit)? = null,
    onReassess: () -> Unit = {},
    section: GoalSettingsSection? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (!state.loaded) return
    val today = remember(viewModel) { viewModel.today() }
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
                changeCurrentWeight = viewModel::changeCurrentWeight,
                changeTargetWeight = viewModel::changeTargetWeight,
                changePeriodWeeks = viewModel::changePeriodWeeks,
            ),
        onUseSuggestion = viewModel::useRecordSuggestion,
        onDecrease = viewModel::decrease,
        onIncrease = viewModel::increase,
        onCancel = viewModel::cancel,
        onBack = onBack,
        onReassess = onReassess,
        today = today,
        section = section,
    )
}

/**
 * 디자인 181 순서: 적용 시점 안내 → 목표 종류 키 → 목표 값 스테퍼 → 주간 빈도 키 → 실력 재기 → 아래 "변경 예약하기".
 * [section]을 주면 그 항목 카드만 남긴다. 운동 목표는 늘 바로 적용돼 적용 시점 안내를 두지 않는다.
 */
@Composable
fun GoalSettingsScreen(
    state: GoalSettingsUiState,
    goalActions: GoalActions,
    onUseSuggestion: () -> Unit,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
    onCancel: (Id) -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    onReassess: () -> Unit = {},
    today: LocalDate = LocalDate.now(ZoneId.systemDefault()),
    section: GoalSettingsSection? = null,
) {
    if (state.snapshot == null) return
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val showGoal = section != GoalSettingsSection.WEEKLY_FREQUENCY
    val showFrequency = section != GoalSettingsSection.GOAL
    LearnRunSettingsPage(
        title =
            stringResource(
                when (section) {
                    GoalSettingsSection.GOAL -> R.string.settings_goal_title_goal
                    GoalSettingsSection.WEEKLY_FREQUENCY -> R.string.settings_goal_title_frequency
                    null -> R.string.settings_goal_title
                },
            ),
        onBack = onBack,
        backContentDescription = stringResource(R.string.settings_goal_back),
        modifier = modifier,
        headerObject = if (showGoal) stopwatchOf(state.goal) else null,
        bottomBar = {
            LearnRunKeycapButton(
                text = stringResource(R.string.settings_goal_save),
                onClick = goalActions.submit,
                enabled = !state.saving,
                modifier = Modifier.testTag(GoalSettingsTestTags.SAVE),
            )
        },
    ) {
        if (showFrequency) Notice(state.hasStage, today, frequencyOnly = !showGoal)
        if (showGoal) {
            AxisCard(state.goal, goalActions)
            ValueCard(state.goal, goalActions, state.recordSuggestionMs, onUseSuggestion)
        }
        // 주간 빈도 화면에서도 저장하면 현재 목표를 같이 검사하므로 위반 문구는 두 화면 모두 보인다.
        state.goal.violations.firstOrNull()?.let {
            Text(
                text = stringResource(goalErrorText(it.code)),
                style = LearnRunTheme.typography.bodySmall,
                color = colors.cautionText,
                modifier = Modifier.padding(horizontal = spacing.xs).testTag(GoalTestTags.ERROR),
            )
        }
        if (showFrequency) {
            FrequencyCard(
                count = state.weeklyFrequency,
                canDecrease = state.canDecrease,
                canIncrease = state.canIncrease,
                onDecrease = onDecrease,
                onIncrease = onIncrease,
            )
        }
        if (showGoal) MeasurementCard(state, onReassess)
        if (showFrequency && state.pending.isNotEmpty()) {
            PendingChanges(state.pending, enabled = !state.saving, onCancel = onCancel)
        }
        state.saved?.let { saved ->
            Text(
                text =
                    when (saved) {
                        GoalSettingsSaved.Applied -> {
                            stringResource(R.string.settings_goal_saved_applied)
                        }

                        GoalSettingsSaved.Unchanged -> {
                            stringResource(R.string.settings_goal_unchanged)
                        }

                        GoalSettingsSaved.Cancelled -> {
                            stringResource(R.string.settings_goal_saved_cancelled)
                        }

                        is GoalSettingsSaved.Reserved -> {
                            stringResource(
                                if (saved.appliedImmediately) R.string.settings_goal_saved_mixed else R.string.settings_goal_saved_reserved,
                                dateText(saved.effectiveOn),
                            )
                        }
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
    }
}

/**
 * 언제 적용되는지 알리는 옅은 파랑 안내. 스테이지를 시작했으면 다음 주 월요일 날짜를 굵게 쓴다.
 * [frequencyOnly]면 주간 빈도 화면이라 목표 이야기를 빼고 주간 빈도 적용 시점만 쓴다.
 */
@Composable
private fun Notice(
    hasStage: Boolean,
    today: LocalDate,
    frequencyOnly: Boolean,
) {
    val text =
        if (hasStage) {
            val monday = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
            val bold = stringResource(R.string.settings_goal_notice_reserve_date, monday.monthValue, monday.dayOfMonth)
            val sentence =
                stringResource(
                    if (frequencyOnly) R.string.settings_goal_notice_reserve_frequency else R.string.settings_goal_notice_reserve,
                    bold,
                )
            val start = sentence.indexOf(bold)
            buildAnnotatedString {
                append(sentence)
                if (start >= 0) addStyle(SpanStyle(fontWeight = LearnRunTheme.typography.label.fontWeight), start, start + bold.length)
            }
        } else {
            AnnotatedString(stringResource(R.string.settings_goal_notice_immediate))
        }
    LearnRunSettingsNote(
        text = text,
        icon = DesignR.drawable.ic_lucide_clock,
        textModifier = Modifier.testTag(GoalSettingsTestTags.NOTICE),
    )
}

private data class AxisOption(
    val axis: Axis,
    @param:StringRes val title: Int,
    @param:StringRes val description: Int,
    @param:DrawableRes val icon: Int,
)

private val axisOptions =
    listOf(
        AxisOption(
            Axis.DURATION,
            R.string.settings_goal_axis_duration,
            R.string.settings_goal_axis_duration_note,
            DesignR.drawable.ic_lucide_timer,
        ),
        AxisOption(
            Axis.DISTANCE,
            R.string.settings_goal_axis_distance,
            R.string.settings_goal_axis_distance_note,
            DesignR.drawable.ic_lucide_route,
        ),
        AxisOption(
            Axis.RECORD,
            R.string.settings_goal_axis_record,
            R.string.settings_goal_axis_record_note,
            DesignR.drawable.ic_lucide_zap,
        ),
    )

/** 목표 종류 키 세 개를 한 줄에 두고, 고른 목표의 설명을 바로 아래에 보인다. 체중 줄이기는 설정에서 새로 고르지 않고, 이미 체중 목표면 아래 입력 카드만 보인다. */
@Composable
private fun AxisCard(
    goal: GoalUiState,
    actions: GoalActions,
) {
    val spacing = LearnRunTheme.spacing
    SectionCard(title = stringResource(R.string.settings_goal_axis_question)) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = spacing.sm)
                .selectableGroup()
                .testTag(GoalSettingsTestTags.AXIS),
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            axisOptions.forEach { option ->
                AxisKey(
                    option = option,
                    selected = goal.axis == option.axis,
                    enabled = goal.loaded,
                    onClick = { actions.selectAxis(option.axis) },
                    modifier = Modifier.weight(1f).testTag(GoalSettingsTestTags.axis(option.axis)),
                )
            }
        }
        val selected = axisOptions.firstOrNull { it.axis == goal.axis }
        AnimatedContent(targetState = selected, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "axisDescription") { option ->
            if (option != null) {
                Text(
                    text = stringResource(option.description),
                    style = LearnRunTheme.typography.caption,
                    color = LearnRunTheme.colors.textSecondary,
                    modifier = Modifier.padding(top = spacing.sm).testTag(GoalSettingsTestTags.AXIS_DESCRIPTION),
                )
            }
        }
    }
}

@Composable
private fun AxisKey(
    option: AxisOption,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    LearnRunToggleKey(selected = selected, onClick = onClick, modifier = modifier, large = true, enabled = enabled) {
        // 한 줄에 세 개를 두려고 아이콘 칸 아래에 제목을 쌓는다. 고른 키 위 아이콘 칸은 흰 면만, 나머지는 옅은 면 아래 lip을 깐다.
        Column(
            Modifier.weight(1f).padding(vertical = spacing.md),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            LearnRunSoftIconTile(
                icon = option.icon,
                background = if (selected) colors.surface else colors.surfaceTint,
                lip = if (selected) colors.surface else colors.cardLip,
                tint = colors.primaryText,
            )
            Text(
                text = stringResource(option.title),
                style = LearnRunTheme.typography.label,
                color = LocalContentColor.current,
                maxLines = 1,
            )
        }
    }
}

/** 고른 종류의 목표 값. 시간·거리는 −/+ 스테퍼, 기록 줄이기는 거리 스테퍼와 목표 기록 칸이다. */
@Composable
private fun ValueCard(
    goal: GoalUiState,
    actions: GoalActions,
    recordSuggestionMs: Long?,
    onUseSuggestion: () -> Unit,
) {
    when (goal.axis) {
        Axis.DURATION -> {
            // 비어 있으면 저장 값(목표 없음)대로 "목표 없음"을 보이고, +를 누르면 가장 짧은 시간부터 시작한다.
            val minutes = goal.durationMinutes.toIntOrNull()
            val range = OnboardingRules.DURATION_MINUTES
            val step = OnboardingRules.DURATION_STEP_MINUTES
            StepperCard(
                title = stringResource(R.string.settings_goal_duration_title),
                note = stringResource(R.string.settings_goal_duration_note, range.first, range.last, step),
                value = minutes?.toString(),
                unit = stringResource(R.string.settings_goal_unit_minutes),
                canDecrease = minutes != null && minutes > range.first,
                canIncrease = minutes == null || minutes < range.last,
                onDecrease = { minutes?.let { actions.changeDuration((it - step).coerceIn(range).toString()) } },
                onIncrease = { actions.changeDuration((minutes?.plus(step) ?: range.first).coerceIn(range).toString()) },
                decreaseLabel = stringResource(R.string.settings_goal_duration_decrease, OnboardingRules.DURATION_STEP_MINUTES),
                increaseLabel = stringResource(R.string.settings_goal_duration_increase, OnboardingRules.DURATION_STEP_MINUTES),
            )
        }

        Axis.DISTANCE, Axis.RECORD -> {
            DistanceCard(goal, actions)
            if (goal.axis == Axis.RECORD) RecordTimeCard(goal, actions, recordSuggestionMs, onUseSuggestion)
        }

        Axis.WEIGHT -> {
            WeightCard(goal, actions)
        }

        null -> {
            Unit
        }
    }
}

/** 체중 줄이기 입력. 온보딩과 같은 [WeightGoalSection]을 쓰고, 현재 체중이 없으면 먼저 받는다(AS6). */
@Composable
private fun WeightCard(
    goal: GoalUiState,
    actions: GoalActions,
) {
    SectionCard(title = stringResource(R.string.settings_goal_weight_title)) {
        Column(
            Modifier.fillMaxWidth().padding(top = LearnRunTheme.spacing.md).testTag(GoalSettingsTestTags.VALUE),
            verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md),
        ) {
            WeightGoalSection(
                state = goal.weight,
                onCurrentChange = actions.changeCurrentWeight,
                onTargetChange = actions.changeTargetWeight,
                onPeriodChange = actions.changePeriodWeeks,
            )
        }
    }
}

@Composable
private fun DistanceCard(
    goal: GoalUiState,
    actions: GoalActions,
) {
    val range = OnboardingRules.DISTANCE_RANGE_METERS
    val step = OnboardingRules.DISTANCE_STEP_METERS
    // 비어 있으면 저장 값(목표 없음)대로 "목표 없음"을 보이고, +를 누르면 가장 짧은 거리부터 시작한다.
    val meters = goal.distanceKm.toDoubleOrNull()?.times(METERS_PER_KM)
    StepperCard(
        title = stringResource(R.string.settings_goal_distance_title),
        note = stringResource(R.string.settings_goal_distance_note),
        value = meters?.let(::kmText),
        unit = stringResource(R.string.settings_goal_unit_km),
        canDecrease = meters != null && meters > range.start,
        canIncrease = meters == null || meters < range.endInclusive,
        onDecrease = { meters?.let { actions.choosePreset((it - step).coerceIn(range)) } },
        onIncrease = { actions.choosePreset((meters?.plus(step) ?: range.start).coerceIn(range)) },
        decreaseLabel = stringResource(R.string.settings_goal_distance_decrease),
        increaseLabel = stringResource(R.string.settings_goal_distance_increase),
    )
}

private const val METERS_PER_KM = 1_000.0

@Composable
private fun RecordTimeCard(
    goal: GoalUiState,
    actions: GoalActions,
    recordSuggestionMs: Long?,
    onUseSuggestion: () -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    SectionCard(title = stringResource(R.string.settings_goal_record_title)) {
        Row(Modifier.padding(top = spacing.md), horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
            LearnRunTextField(
                value = goal.recordMinutes,
                onValueChange = actions.changeRecordMinutes,
                suffix = stringResource(R.string.settings_goal_unit_minutes),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f).testTag(GoalTestTags.RECORD_MINUTES),
            )
            LearnRunTextField(
                value = goal.recordSeconds,
                onValueChange = actions.changeRecordSeconds,
                suffix = stringResource(R.string.settings_goal_unit_seconds),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f).testTag(GoalTestTags.RECORD_SECONDS),
            )
        }
        if (recordSuggestionMs != null) {
            val seconds = recordSuggestionMs / 1_000
            LearnRunTextLink(
                text = stringResource(R.string.settings_goal_record_suggestion, seconds / SECONDS_PER_MINUTE, seconds % SECONDS_PER_MINUTE),
                onClick = onUseSuggestion,
                modifier = Modifier.testTag(GoalTestTags.RECORD_SUGGESTION),
            )
        }
    }
}

/** 원본 목표 시간 카드. 왼쪽 제목·범위, 오른쪽 −·값·+ 키. 값이 바뀌면 숫자가 위아래로 넘어간다. [value]가 null이면 "목표 없음"을 보인다. */
@Composable
private fun StepperCard(
    title: String,
    note: String,
    value: String?,
    unit: String,
    canDecrease: Boolean,
    canIncrease: Boolean,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
    decreaseLabel: String,
    increaseLabel: String,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val tags = GoalSettingsTestTags.stepper
    LearnRunCard(
        Modifier.fillMaxWidth().testTag(GoalSettingsTestTags.VALUE),
        // 둥근 키의 터치 영역(48)이 보이는 크기(44)보다 커서 위아래 여백을 원본보다 조금 줄인다.
        contentPadding = PaddingValues(horizontal = spacing.lg, vertical = spacing.md),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.md), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(text = title, style = LearnRunTheme.typography.title, color = colors.textPrimary)
                Text(text = note, style = LearnRunTheme.typography.caption, color = colors.textSecondary)
            }
            LearnRunRoundIconButton(
                icon = DesignR.drawable.ic_lucide_minus,
                contentDescription = decreaseLabel,
                onClick = { if (canDecrease) onDecrease() },
                modifier = Modifier.testTag(tags.minus),
            )
            Row(
                modifier = Modifier.widthIn(min = LearnRunTheme.sizes.choiceTile + spacing.lg).testTag(tags.count),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.Bottom,
            ) {
                AnimatedContent(targetState = value, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "goalValue") {
                    if (it == null) {
                        Text(
                            text = stringResource(R.string.settings_goal_none),
                            style = LearnRunTheme.typography.label,
                            color = colors.textSecondary,
                        )
                    } else {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                text = it,
                                style = LearnRunTheme.typography.numberLarge.copy(fontSize = LearnRunTheme.typography.display.fontSize),
                            )
                            Text(
                                text = unit,
                                style = LearnRunTheme.typography.label,
                                color = colors.textPrimary,
                                modifier = Modifier.padding(start = spacing.xxs / 2),
                            )
                        }
                    }
                }
            }
            LearnRunRoundIconButton(
                icon = DesignR.drawable.ic_lucide_plus,
                contentDescription = increaseLabel,
                onClick = { if (canIncrease) onIncrease() },
                modifier = Modifier.testTag(tags.plus),
            )
        }
    }
}

/** 주간 빈도 −/+(2~5회). 온보딩 주간 빈도 단계와 같은 스테퍼와 범위 눈금을 쓴다. 요일은 정하지 않는다. */
@Composable
private fun FrequencyCard(
    count: Int,
    canDecrease: Boolean,
    canIncrease: Boolean,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val range = OnboardingRules.WEEKLY_FREQUENCY
    SectionCard(
        title = stringResource(R.string.onboarding_frequency_title),
        trailing = {
            Text(
                stringResource(R.string.settings_goal_flags, count),
                style = LearnRunTheme.typography.labelSmall,
                color = colors.textSecondary,
            )
        },
        modifier = Modifier.testTag(GoalSettingsTestTags.WEEKLY_FREQUENCY),
    ) {
        Column(
            Modifier.padding(top = spacing.md),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(spacing.lg),
        ) {
            FrequencyStepper(
                count = count,
                canDecrease = canDecrease,
                canIncrease = canIncrease,
                onDecrease = onDecrease,
                onIncrease = onIncrease,
                tags = GoalSettingsTestTags.frequencyStepper,
                unit = stringResource(R.string.onboarding_frequency_times),
            )
            // 고를 수 있는 범위 눈금. 숫자는 −/+로만 바꾸고 눈금은 보여 주기만 한다.
            Row(
                modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                range.forEach { n ->
                    LearnRunChoiceChip(
                        text = n.toString(),
                        selected = n == count,
                        onClick = null,
                        numeric = true,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Text(
                text = stringResource(R.string.settings_goal_frequency_note),
                style = LearnRunTheme.typography.caption,
                color = colors.textSecondary,
            )
        }
    }
}

/** 실력 재기(003 재측정) 진입. 마지막 유효 측정의 날짜와 이어 달린 시간을 함께 보인다. */
@Composable
private fun MeasurementCard(
    state: GoalSettingsUiState,
    onReassess: () -> Unit,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val last = state.snapshot?.lastValidMeasurement
    // 유효한 측정이 없으면 날짜·시간 안내 없이 제목만 둔다.
    val date = last?.measuredAt?.atZone(ZoneId.systemDefault())?.toLocalDate()
    val minutes = last?.sustainedMs?.div(MS_PER_MINUTE)?.toInt()
    LearnRunCard(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onReassess)
            .testTag(GoalSettingsTestTags.MEASUREMENT),
        contentPadding = PaddingValues(horizontal = spacing.lg, vertical = spacing.section),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.md), verticalAlignment = Alignment.CenterVertically) {
            SettingsKey(icon = DesignR.drawable.ic_lucide_target, tone = SettingsKeyTone.PRIMARY, size = LearnRunTheme.sizes.roundButton)
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.settings_goal_measurement),
                    style = LearnRunTheme.typography.title,
                    color = colors.textPrimary,
                )
                if (date != null && minutes != null) {
                    Text(
                        text = stringResource(R.string.settings_goal_measurement_note, date.monthValue, date.dayOfMonth, minutes),
                        style = LearnRunTheme.typography.caption,
                        color = colors.textSecondary,
                    )
                }
            }
            Icon(
                painter = painterResource(DesignR.drawable.ic_lucide_chevron_right),
                contentDescription = null,
                tint = colors.textSecondary,
                modifier = Modifier.size(LearnRunTheme.sizes.icon),
            )
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    LearnRunCard(
        modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = spacing.lg, end = spacing.lg, top = spacing.md, bottom = spacing.lg),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                style = LearnRunTheme.typography.title,
                color = LearnRunTheme.colors.textPrimary,
                modifier = Modifier.weight(1f),
            )
            trailing?.invoke()
        }
        Box(Modifier.padding(top = spacing.xxs)) { Column { content() } }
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
        // 목표는 바로 적용되고 주간 빈도만 예약된다.
        pending
            .mapNotNull { r ->
                (r.newValue as? GoalChangeValue.WeeklyFrequency)?.let { r to it.count }
            }.forEachIndexed { index, (reservation, count) ->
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
                        Text(
                            text =
                                stringResource(
                                    R.string.settings_goal_pending_item,
                                    stringResource(R.string.settings_goal_weekly_frequency),
                                    stringResource(R.string.settings_goal_weekly_frequency_value, count),
                                ),
                            style = LearnRunTheme.typography.body,
                            color = colors.textPrimary,
                        )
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

/** 머리 소품 스톱워치. 시간 목표는 분을, 거리·기록 목표는 거리를 띄운다. */
@Composable
private fun stopwatchOf(goal: GoalUiState): SettingsObjectKind.Stopwatch {
    val minutes = stringResource(R.string.settings_goal_unit_minutes)
    val km = stringResource(R.string.settings_goal_unit_km)
    // 목표 값이 비어 있으면 단위도 비운다(단위만 떠 있지 않게).
    return when (goal.axis) {
        Axis.DURATION -> SettingsObjectKind.Stopwatch(goal.durationMinutes, minutes.takeIf { goal.durationMinutes.isNotBlank() }.orEmpty())
        Axis.DISTANCE, Axis.RECORD -> SettingsObjectKind.Stopwatch(goal.distanceKm, km.takeIf { goal.distanceKm.isNotBlank() }.orEmpty())
        Axis.WEIGHT -> SettingsObjectKind.Stopwatch(goal.weight.targetKg, stringResource(R.string.settings_goal_unit_kg))
        null -> SettingsObjectKind.Stopwatch("", "")
    }
}

@Composable
private fun dateText(date: LocalDate): String = stringResource(R.string.settings_goal_date, date.monthValue, date.dayOfMonth)

@Composable
private fun goalText(
    axis: Axis?,
    goal: Goal?,
    targetDistanceMeters: Double?,
): String {
    val none = stringResource(R.string.settings_goal_none)
    return when (axis) {
        Axis.DURATION -> {
            goal?.durationMs?.let { stringResource(R.string.settings_goal_minutes, it / MS_PER_MINUTE) } ?: none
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
                stringResource(R.string.settings_goal_record, distance, seconds / SECONDS_PER_MINUTE, seconds % SECONDS_PER_MINUTE)
            }
        }

        Axis.WEIGHT -> {
            goal?.targetWeightKg?.let { stringResource(R.string.settings_goal_weight_target, kgText(it)) }
                ?: stringResource(R.string.settings_goal_weight)
        }

        null -> {
            none
        }
    }
}

private fun kgText(kg: Double): String = BigDecimal.valueOf(kg).stripTrailingZeros().toPlainString()

// 목표 입력 위반 문구. 온보딩 목표 화면(GoalScreen)과 같은 대응이다.
@StringRes
private fun goalErrorText(code: String): Int =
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

private val previewSnapshot =
    GoalSettingsSnapshot(
        profile = UserProfile.initial(Id(UUID.fromString("00000000-0000-4000-8000-000000000079"))),
        stage = null,
        pending = emptyList(),
        lastValidMeasurement = null,
    )

private val previewActions = GoalActions({}, {}, {}, {}, {}, {}, {})

@Preview(name = "설정 목표 · 체중 줄이기 현재 체중 먼저", widthDp = 390, heightDp = 1400)
@Composable
private fun GoalSettingsWeightEmptyPreview() {
    LearnRunTheme {
        GoalSettingsScreen(
            state =
                GoalSettingsUiState(
                    snapshot = previewSnapshot,
                    goal =
                        GoalUiState(
                            loaded = true,
                            axis = Axis.WEIGHT,
                            weight =
                                WeightGoalUiState(
                                    loaded = true,
                                    violations = listOf(GoalViolation(GoalValidationCode.CURRENT_WEIGHT_REQUIRED, "currentWeightKg")),
                                ),
                        ),
                    weeklyFrequency = 3,
                ),
            goalActions = previewActions,
            onUseSuggestion = {},
            onDecrease = {},
            onIncrease = {},
            onCancel = {},
            today = LocalDate.of(2026, 10, 29),
        )
    }
}

@Preview(name = "설정 목표 · 체중 줄이기 목표 63kg 저장", widthDp = 390, heightDp = 1400)
@Composable
private fun GoalSettingsWeightSavedPreview() {
    LearnRunTheme {
        GoalSettingsScreen(
            state =
                GoalSettingsUiState(
                    snapshot = previewSnapshot,
                    goal =
                        GoalUiState(
                            loaded = true,
                            axis = Axis.WEIGHT,
                            weight = WeightGoalUiState(loaded = true, currentKg = "70", targetKg = "63", periodWeeks = "8"),
                        ),
                    weeklyFrequency = 3,
                    saved = GoalSettingsSaved.Applied,
                ),
            goalActions = previewActions,
            onUseSuggestion = {},
            onDecrease = {},
            onIncrease = {},
            onCancel = {},
            today = LocalDate.of(2026, 10, 29),
        )
    }
}

@Preview(name = "설정 목표 · 거리 목표 없음", widthDp = 390, heightDp = 1400)
@Composable
private fun GoalSettingsDistanceNonePreview() {
    LearnRunTheme {
        GoalSettingsScreen(
            state =
                GoalSettingsUiState(
                    snapshot = previewSnapshot,
                    goal = GoalUiState(loaded = true, axis = Axis.DISTANCE),
                    weeklyFrequency = 3,
                ),
            goalActions = previewActions,
            onUseSuggestion = {},
            onDecrease = {},
            onIncrease = {},
            onCancel = {},
            today = LocalDate.of(2026, 10, 29),
        )
    }
}
