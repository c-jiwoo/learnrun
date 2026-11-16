package com.learnrun.feature.onboarding.settings

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.JourneyGoalDirectInput
import com.learnrun.core.designsystem.component.JourneyGoalInputUnit
import com.learnrun.core.designsystem.component.JourneyGoalOption
import com.learnrun.core.designsystem.component.JourneyGoalPicker
import com.learnrun.core.designsystem.component.JourneyGoalStepTag
import com.learnrun.core.designsystem.component.JourneyGoalStepper
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunChoiceChip
import com.learnrun.core.designsystem.component.LearnRunConfirmDialog
import com.learnrun.core.designsystem.component.LearnRunFormDialog
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunSettingsNote
import com.learnrun.core.designsystem.component.LearnRunSettingsPage
import com.learnrun.core.designsystem.component.LearnRunSoftIconTile
import com.learnrun.core.designsystem.component.LearnRunTextLink
import com.learnrun.core.designsystem.component.LearnRunToggleKey
import com.learnrun.core.designsystem.component.diorama.SettingsKey
import com.learnrun.core.designsystem.component.diorama.SettingsKeyTone
import com.learnrun.core.designsystem.component.diorama.SettingsObjectKind
import com.learnrun.core.designsystem.component.keycap
import com.learnrun.core.designsystem.format.topicParticle
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.GoalChangeValue
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.onboarding.OnboardingRules
import com.learnrun.core.domain.stage.JourneyGoalRange
import com.learnrun.core.domain.stage.JourneyGoalSteps
import com.learnrun.core.domain.stage.JourneyGoalUnit
import com.learnrun.core.domain.stage.JourneyPreview
import com.learnrun.feature.onboarding.R
import com.learnrun.feature.onboarding.frequency.FrequencyStepper
import com.learnrun.feature.onboarding.frequency.StepperTags
import com.learnrun.feature.onboarding.goal.GoalActions
import com.learnrun.feature.onboarding.goal.GoalAxisInput
import com.learnrun.feature.onboarding.goal.GoalError
import com.learnrun.feature.onboarding.goal.GoalTestTags
import com.learnrun.feature.onboarding.goal.GoalUiState
import com.learnrun.feature.onboarding.goal.SettingsGoalInput
import com.learnrun.feature.onboarding.goal.fixedGoalAxis
import com.learnrun.feature.onboarding.goal.kmText
import com.learnrun.feature.onboarding.goal.label
import com.learnrun.feature.onboarding.goal.missingRequired
import com.learnrun.feature.onboarding.goal.settingsMissingRequired
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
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
    const val PICK = "settings_goal_pick"
    const val PICK_INPUT = "settings_goal_pick_input"
    const val PICK_STEP = "settings_goal_pick_step"
    const val JOURNEY_END = "settings_goal_journey_end"

    val stepper = StepperTags("settings_goal_minus", "settings_goal_count", "settings_goal_plus")

    val frequencyStepper = StepperTags("settings_goal_frequency_minus", "settings_goal_frequency_count", "settings_goal_frequency_plus")

    fun axis(axis: Axis) = "settings_goal_axis_${axis.name}"

    fun frequencyChip(count: Int) = "settings_goal_frequency_chip_$count"

    fun pickOption(index: Int) = "settings_goal_pick_option_$index"

    fun pending(id: Id) = "settings_goal_pending_$id"

    fun cancel(id: Id) = "settings_goal_cancel_$id"
}

private const val MS_PER_MINUTE = 60_000L
private const val SECONDS_PER_MINUTE = 60

/** 설정 목록에서 연 행. 운동 목표 행은 목표 종류·값·실력 측정만, 주간 빈도 행은 주간 빈도와 적용 예정만 보인다. */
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
    onJourneyReplaced: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // 목표를 바꿔 새 여정이 생기면 홈으로 보내 새 여정을 바로 보게 한다(FR-018).
    LaunchedEffect(state.journeyReplaced) {
        if (state.journeyReplaced) {
            viewModel.consumeJourneyReplaced()
            onJourneyReplaced()
        }
    }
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
                changeTargetDistance = viewModel::changeTargetDistance,
                snapDuration = viewModel::snapDuration,
                snapDistance = viewModel::snapDistance,
            ),
        onUseSuggestion = viewModel::useRecordSuggestion,
        onDecrease = viewModel::decrease,
        onIncrease = viewModel::increase,
        onCancel = viewModel::cancel,
        onBack = onBack,
        onReassess = onReassess,
        today = today,
        section = section,
        pickActions =
            GoalPickActions(
                select = viewModel::selectPickOption,
                changeInput = viewModel::changePickInput,
                step = viewModel::stepPick,
                confirm = viewModel::confirmPick,
                dismiss = viewModel::dismissPick,
            ),
        onConfirmJourneyEnd = viewModel::confirmJourneyEnd,
        onDismissJourneyEnd = viewModel::dismissJourneyEnd,
        onSelectFrequency = viewModel::selectWeeklyFrequency,
    )
}

/** 저장 전 닿는 목표 고르기(T182) 동작. 디버그 화면·테스트는 기본값(아무 일도 안 함)을 쓴다. */
class GoalPickActions(
    val select: (Int) -> Unit = {},
    val changeInput: (String) -> Unit = {},
    val step: (Goal) -> Unit = {},
    val confirm: () -> Unit = {},
    val dismiss: () -> Unit = {},
)

/**
 * 디자인 181 순서: 적용 시점 안내 → 목표 종류 키 → 목표 값 → 주간 빈도 키 → 실력 측정 → 아래 "저장".
 * 목표 값은 온보딩 목표 화면과 같은 카드(고정값 + 선택 최종 목표)다(T182, 2026-11-09).
 * [section]을 주면 그 항목 카드만 남긴다. 운동 목표는 늘 바로 적용돼 적용 시점 안내를 두지 않는다.
 * 저장 전 닿는 목표 고르기([GoalSettingsUiState.goalPick])와 여정 종료 확인([GoalSettingsUiState.confirmJourneyEnd])은 대화상자로 띄운다.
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
    pickActions: GoalPickActions = GoalPickActions(),
    onConfirmJourneyEnd: () -> Unit = {},
    onDismissJourneyEnd: () -> Unit = {},
    onSelectFrequency: (Int) -> Unit = {},
) {
    if (state.snapshot == null) return
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val showGoal = section != GoalSettingsSection.WEEKLY_FREQUENCY
    val showFrequency = section != GoalSettingsSection.GOAL
    // 칸 밖 빈 곳을 누르면 초점을 풀어 키패드를 내리고 커서도 지운다(2026-11-16 사용자 결정).
    val focusManager = LocalFocusManager.current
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
        modifier = modifier.pointerInput(Unit) { detectTapGestures(onTap = { focusManager.clearFocus() }) },
        headerObject = if (showGoal) goalObjectOf(state.goal) else null,
        bottomBar = {
            LearnRunKeycapButton(
                text = stringResource(R.string.settings_goal_save),
                onClick = goalActions.submit,
                // 바꾼 것이 없거나 필수 칸(고정값, 첫 측정 뒤에는 목표도)이 비면 잠근다(T199, 019 FR-005). 주간 빈도만 보는 화면은
                // 목표 칸을 고칠 수 없어 온보딩 규칙(최종 목표를 넣었을 때의 고정값)만 본다.
                enabled =
                    !state.saving && state.changed &&
                        if (showGoal) {
                            !state.goal.settingsMissingRequired(state.targetRequired)
                        } else {
                            state.goal.missingRequired() == null
                        },
                modifier = Modifier.testTag(GoalSettingsTestTags.SAVE),
            )
        },
    ) {
        if (showFrequency) Notice(state.hasStage, today, frequencyOnly = !showGoal)
        if (showGoal) {
            AxisCard(state.goal, goalActions)
            // 위반 문구는 온보딩과 같이 입력 카드 안에 보인다.
            GoalAxisInput(state.goal.axis?.fixedGoalAxis(), state.goal, goalActions, settingsGoalInput(state))
            state.recordSuggestionMs?.let { RecordSuggestion(it, onUseSuggestion) }
        } else {
            // 주간 빈도 화면에서도 저장하면 현재 목표를 같이 검사하므로 위반 문구를 보인다.
            Box(Modifier.padding(horizontal = spacing.xs)) { GoalError(state.goal) }
        }
        if (showFrequency) {
            FrequencyCard(
                count = state.weeklyFrequency,
                canDecrease = state.canDecrease,
                canIncrease = state.canIncrease,
                onDecrease = onDecrease,
                onIncrease = onIncrease,
                onSelect = onSelectFrequency,
            )
        }
        if (showGoal) MeasurementCard(onReassess)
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

                        GoalSettingsSaved.Cancelled -> {
                            stringResource(R.string.settings_goal_saved_cancelled)
                        }

                        // 적용일은 바로 위 "적용 예정" 카드에 있어 주간 빈도만 예약했으면 다시 쓰지 않는다.
                        is GoalSettingsSaved.Reserved -> {
                            if (saved.appliedImmediately) {
                                stringResource(R.string.settings_goal_saved_mixed, dateText(saved.effectiveOn))
                            } else {
                                stringResource(R.string.settings_goal_saved_reserved)
                            }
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
    state.goalPick?.let { GoalPickDialog(it, pickActions) }
    if (state.confirmJourneyEnd) {
        LearnRunConfirmDialog(
            title = stringResource(R.string.settings_goal_journey_end_title),
            message = stringResource(R.string.settings_goal_journey_end_message),
            confirmText = stringResource(R.string.settings_goal_journey_end_confirm),
            dismissText = stringResource(R.string.settings_goal_journey_end_dismiss),
            onConfirm = onConfirmJourneyEnd,
            onDismiss = onDismissJourneyEnd,
            modifier = Modifier.testTag(GoalSettingsTestTags.JOURNEY_END),
        )
    }
}

/**
 * 30단계로 닿지 않는 최종 목표를 저장하려 할 때 닿는 목표를 고르게 한다(FR-029, 004 FR-010). 003 측정 결과 화면·004 다음 목표 정하기와
 * 같은 [JourneyGoalPicker]이고 후보는 닿을 수 있는 가장 어려운 값 하나를 골라 둔다. 고른 값이 프로필 최종 목표가 된다.
 */
@Composable
private fun GoalPickDialog(
    pick: GoalPickUiState,
    actions: GoalPickActions,
) {
    val preview = pick.preview
    val range = preview.goalInputRange
    LearnRunFormDialog(
        title = stringResource(R.string.settings_goal_pick_title),
        confirmText = stringResource(R.string.settings_goal_pick_confirm),
        dismissText = stringResource(R.string.settings_goal_pick_dismiss),
        onConfirm = actions.confirm,
        onDismiss = actions.dismiss,
        confirmEnabled = pick.canConfirm,
    ) {
        JourneyGoalPicker(
            options = preview.intermediateOptions.map { JourneyGoalOption(journeyGoalText(it)) },
            selectedIndex = pick.selectedIndex,
            onSelect = actions.select,
            modifier = Modifier.testTag(GoalSettingsTestTags.PICK),
            notice = pickNotice(preview),
            stepper = pick.steps?.let { pickStepper(it, pick.stepped, actions.step) },
            directInput =
                range?.takeIf { pick.steps == null }?.let {
                    JourneyGoalDirectInput(
                        value = pick.directText,
                        onValueChange = actions.changeInput,
                        unit = if (it.unit == JourneyGoalUnit.TENTH_KM) JourneyGoalInputUnit.KILOMETERS else JourneyGoalInputUnit.MINUTES,
                        rangeText = rangeText(it),
                        label = stringResource(R.string.settings_goal_pick_direct),
                        errorText =
                            pick.directError?.let {
                                stringResource(
                                    when (it) {
                                        GoalPickDirectError.INVALID -> R.string.settings_goal_pick_invalid
                                        GoalPickDirectError.OUT_OF_RANGE -> R.string.settings_goal_pick_out_of_range
                                    },
                                )
                            },
                    )
                },
            optionModifier = { Modifier.testTag(GoalSettingsTestTags.pickOption(it)) },
            inputModifier = Modifier.testTag(GoalSettingsTestTags.PICK_INPUT),
        )
    }
}

/** 늘리기·줄이기 +/− 조절기(T192, 004 FR-010 2026-11-10). 고르기 창은 넣은 목표가 닿지 않을 때만 열려 시작 값은 어려운 쪽 끝이다. */
@Composable
private fun pickStepper(
    steps: JourneyGoalSteps,
    current: Goal?,
    onStep: (Goal) -> Unit,
): JourneyGoalStepper {
    val index = steps.indexOf(current).takeIf { it >= 0 } ?: steps.startIndex
    val goal = steps.values[index]
    val reduce = steps.kind == JourneyKind.REDUCE
    return JourneyGoalStepper(
        value = stepValueText(goal, reduce),
        prefix =
            if (reduce) {
                goal.distanceMeters?.let {
                    stringResource(R.string.settings_goal_pick_step_distance, stringResource(R.string.settings_goal_pick_km, kmText(it)))
                }
            } else {
                goal.durationMs?.let { stringResource(R.string.settings_goal_pick_step_duration, minutesText(it)) }
            },
        easyEnd = stepValueText(steps.easiest, reduce),
        hardEnd = stepValueText(steps.hardest, reduce),
        tag =
            when {
                steps.ownGoal -> JourneyGoalStepTag.MY_GOAL
                reduce -> JourneyGoalStepTag.FASTEST
                else -> JourneyGoalStepTag.FARTHEST
            },
        showTag = index == steps.startIndex,
        canEasier = index > 0,
        canHarder = index < steps.values.lastIndex,
        onEasier = { steps.values.getOrNull(index - 1)?.let(onStep) },
        onHarder = { steps.values.getOrNull(index + 1)?.let(onStep) },
        testTagPrefix = GoalSettingsTestTags.PICK_STEP,
    )
}

@Composable
private fun stepValueText(
    goal: Goal,
    reduce: Boolean,
): String =
    if (reduce) {
        minutesText(goal.targetTimeMs ?: 0)
    } else {
        stringResource(R.string.settings_goal_pick_km, kmText(goal.distanceMeters ?: 0.0))
    }

/** 닿지 않는 넣은 목표 경고. 넣은 값과 조사를 맞춘다(예: "넣은 목표 40분은", "넣은 목표 8km는", T189). */
@Composable
private fun pickNotice(preview: JourneyPreview): String {
    val final = preview.finalTarget
    val value =
        when (preview.kind) {
            JourneyKind.EXTEND -> final?.distanceMeters?.let { stringResource(R.string.settings_goal_pick_km, kmText(it)) }
            else -> final?.targetTimeMs?.let { minutesText(it) }
        } ?: return stringResource(R.string.settings_goal_pick_notice_plain)
    return stringResource(R.string.settings_goal_pick_notice, value, topicParticle(value))
}

/** 늘리기 "30분 동안 5km", 줄이기 "5km 28분"(예전처럼 초가 있으면 "28분 30초"). */
@Composable
private fun journeyGoalText(goal: Goal): String {
    val duration = goal.durationMs
    val distance = goal.distanceMeters
    val record = goal.targetTimeMs
    return when {
        duration != null && distance != null -> {
            stringResource(R.string.settings_goal_pick_extend, (duration / MS_PER_MINUTE).toInt(), kmText(distance))
        }

        distance != null && record != null -> {
            stringResource(R.string.settings_goal_pick_reduce, kmText(distance), minutesText(record))
        }

        else -> {
            ""
        }
    }
}

@Composable
private fun minutesText(ms: Long): String {
    val seconds = ms / 1_000
    val minutes = (seconds / SECONDS_PER_MINUTE).toInt()
    val rest = (seconds % SECONDS_PER_MINUTE).toInt()
    return if (rest == 0) {
        stringResource(R.string.settings_goal_pick_minutes, minutes)
    } else {
        stringResource(R.string.settings_goal_pick_minutes_seconds, minutes, rest)
    }
}

/** 직접 입력 범위 안내. 작은 수부터 쓴다(줄이기는 어려운 값이 작은 기록이다). */
@Composable
private fun rangeText(range: JourneyGoalRange): String =
    if (range.unit == JourneyGoalUnit.TENTH_KM) {
        val easiest = range.easiest.distanceMeters ?: 0.0
        val hardest = range.hardest.distanceMeters ?: 0.0
        stringResource(R.string.settings_goal_pick_range_km, kmText(minOf(easiest, hardest)), kmText(maxOf(easiest, hardest)))
    } else {
        val easiest = minutesOf(range.easiest)
        val hardest = minutesOf(range.hardest)
        stringResource(R.string.settings_goal_pick_range_minutes, minOf(easiest, hardest), maxOf(easiest, hardest))
    }

// 분 단위 범위 값. 줄이기는 기록, 시간 버티기는 시간이다.
private fun minutesOf(goal: Goal): Int = ((goal.targetTimeMs ?: goal.durationMs ?: 0L) / MS_PER_MINUTE).toInt()

/**
 * 목표 칸이 비었을 때 흐리게 보일 글자. 목표 기록은 예상 기록이고 환산하지 못하면 "–"다(T199).
 * 시간 고정의 목표 거리는 예상 거리 대신 늘 "–"로 둔다(2026-11-16 사용자 결정).
 */
@Composable
private fun settingsGoalInput(state: GoalSettingsUiState): SettingsGoalInput {
    val empty = stringResource(R.string.settings_goal_empty)
    return SettingsGoalInput(
        targetDistancePlaceholder = empty,
        recordPlaceholder = state.recordPredictionMinutes?.toString() ?: empty,
        targetRequired = state.targetRequired,
    )
}

/** 거리 고정 목표 기록을 비웠을 때 보이는 예상 기록 참고값(FR-029). 누르면 분 단위로 목표 기록 칸에 넣는다. */
@Composable
private fun RecordSuggestion(
    suggestionMs: Long,
    onUse: () -> Unit,
) {
    val seconds = suggestionMs / 1_000
    LearnRunTextLink(
        text = stringResource(R.string.settings_goal_record_suggestion, seconds / SECONDS_PER_MINUTE, seconds % SECONDS_PER_MINUTE),
        onClick = onUse,
        modifier = Modifier.padding(horizontal = LearnRunTheme.spacing.xs).testTag(GoalTestTags.RECORD_SUGGESTION),
    )
}

/**
 * 언제 적용되는지 알리는 옅은 파랑 안내. 스테이지를 시작했을 때만 다음 주 월요일 날짜를 굵게 쓴다. 첫 측정 전에는 바로 적용돼 안내하지 않는다.
 * [frequencyOnly]면 주간 빈도 화면이라 목표 이야기를 빼고 "11월 23일(월)"처럼 "적용 예정" 카드와 같은 날짜로 쓴다.
 */
@Composable
private fun Notice(
    hasStage: Boolean,
    today: LocalDate,
    frequencyOnly: Boolean,
) {
    if (!hasStage) return
    val monday = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
    val bold =
        if (frequencyOnly) {
            dateText(monday)
        } else {
            stringResource(R.string.settings_goal_notice_reserve_date, monday.monthValue, monday.dayOfMonth)
        }
    val sentence =
        stringResource(
            if (frequencyOnly) R.string.settings_goal_notice_reserve_frequency else R.string.settings_goal_notice_reserve,
            bold,
        )
    val start = sentence.indexOf(bold)
    val text =
        buildAnnotatedString {
            append(sentence)
            if (start >= 0) addStyle(SpanStyle(fontWeight = LearnRunTheme.typography.label.fontWeight), start, start + bold.length)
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
    @param:DrawableRes val icon: Int,
)

// 온보딩과 같은 시간 고정·거리 고정 두 개다(2026-11-09, FR-004). 이름도 온보딩 카드와 같은 문구를 쓴다.
private val axisOptions =
    listOf(
        AxisOption(Axis.DURATION, R.string.onboarding_goal_card_duration, DesignR.drawable.ic_lucide_timer),
        AxisOption(Axis.DISTANCE, R.string.onboarding_goal_card_distance, DesignR.drawable.ic_lucide_route),
    )

/**
 * "목표 설정" 카드. 목표 종류 키 두 개를 한 줄에 두고, 바로 아래 옅은 칸에 지금 값으로 "30분 달리기"를 보인다(T199).
 * 예전 기록 줄이기는 거리 고정, 예전 체중 줄이기는 시간 고정으로 보인다([fixedGoalAxis]).
 */
@Composable
private fun AxisCard(
    goal: GoalUiState,
    actions: GoalActions,
) {
    val spacing = LearnRunTheme.spacing
    SectionCard(title = stringResource(R.string.settings_goal_axis_title)) {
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
                    selected = goal.axis?.fixedGoalAxis() == option.axis,
                    enabled = goal.loaded,
                    onClick = { actions.selectAxis(option.axis) },
                    modifier = Modifier.weight(1f).testTag(GoalSettingsTestTags.axis(option.axis)),
                )
            }
        }
        val axis = goal.axis?.fixedGoalAxis()?.takeIf { it == Axis.DURATION || it == Axis.DISTANCE }
        // 축을 바꿔도 설명 문장은 애니메이션 없이 바로 바뀐다(2026-11-16 사용자 결정).
        if (axis != null) {
            // 축 키 아래 lip이 있어 키와 붙어 보이지 않게 lip 두께만큼 더 띄운다.
            AxisDescription(
                text = axisDescription(axis, goal),
                modifier = Modifier.padding(top = spacing.lg + LearnRunTheme.elevation.choice.lip),
            )
        }
    }
}

/** "매번 30분 달리기"·"매번 5km 달리기". 값과 단위만 굵은 주요 글자색이고, 값이 비면 "–"를 쓴다. km는 소수 첫째 자리까지 보인다. */
@Composable
private fun axisDescription(
    axis: Axis,
    goal: GoalUiState,
): AnnotatedString {
    val empty = stringResource(R.string.settings_goal_empty)
    // 값이 비면 대시와 단위 사이를 띄워 "– 분", "– km"로 쓴다(숫자일 때는 "10분", "5km"처럼 붙인다).
    val emptyValue = "$empty "
    val value =
        if (axis == Axis.DURATION) {
            stringResource(R.string.settings_goal_howto_minutes, goal.durationMinutes.ifBlank { emptyValue })
        } else {
            stringResource(R.string.settings_goal_howto_km, goal.distanceKm.toBigDecimalOrNull()?.let(::oneDecimalKm) ?: emptyValue)
        }
    val sentence = stringResource(R.string.settings_goal_howto, value)
    val start = sentence.indexOf(value)
    val typography = LearnRunTheme.typography
    val strong = SpanStyle(fontWeight = typography.numberMedium.fontWeight, color = LearnRunTheme.colors.primaryText)
    return buildAnnotatedString {
        append(sentence)
        if (start >= 0) addStyle(strong, start, start + value.length)
    }
}

// 21.0975 → 21.1, 5 → 5. 칸 값은 그대로 두고 보여 줄 때만 줄인다.
private fun oneDecimalKm(km: BigDecimal): String = km.setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

/** [LearnRunInsetTile] 모양(inset 모서리, 얇은 cardLip)에 옅은 `surfaceTint` 면을 깐 설명 칸. */
@Composable
private fun AxisDescription(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val shape = LearnRunTheme.shapes.inset
    Text(
        text = text,
        style = LearnRunTheme.typography.body,
        color = colors.textStrong,
        modifier =
            modifier
                .fillMaxWidth()
                .keycap(shape, colors.cardLip, LearnRunTheme.elevation.iconKey)
                .clip(shape)
                .background(colors.surfaceTint)
                .padding(horizontal = spacing.md, vertical = spacing.sm)
                .testTag(GoalSettingsTestTags.AXIS_DESCRIPTION),
    )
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
        // 한 줄에 여러 개를 두려고 아이콘 칸 아래에 제목을 쌓는다. 고른 키 위 아이콘 칸은 흰 면만, 나머지는 옅은 면 아래 lip을 깐다.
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

/** 주간 빈도 −/+(1~7회). 온보딩 주간 빈도 단계와 같은 스테퍼를 쓰고, 아래 1~7 키를 누르면 그 값으로 바로 고른다. 요일은 정하지 않는다. */
@Composable
private fun FrequencyCard(
    count: Int,
    canDecrease: Boolean,
    canIncrease: Boolean,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
    onSelect: (Int) -> Unit,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val range = OnboardingRules.WEEKLY_FREQUENCY
    SectionCard(
        title = stringResource(R.string.onboarding_frequency_title),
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
            // 1~7회 키. 누르면 그 횟수로 바로 고른다.
            Row(
                modifier = Modifier.fillMaxWidth().selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                range.forEach { n ->
                    LearnRunChoiceChip(
                        text = n.toString(),
                        selected = n == count,
                        onClick = { onSelect(n) },
                        numeric = true,
                        modifier = Modifier.weight(1f).testTag(GoalSettingsTestTags.frequencyChip(n)),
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

/** 실력 재측정(003 재측정) 진입. 제목만 둔다(T199). */
@Composable
private fun MeasurementCard(onReassess: () -> Unit) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    LearnRunCard(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onReassess)
            .testTag(GoalSettingsTestTags.MEASUREMENT),
        contentPadding = PaddingValues(horizontal = spacing.lg, vertical = spacing.section),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.md), verticalAlignment = Alignment.CenterVertically) {
            SettingsKey(icon = DesignR.drawable.ic_lucide_target, tone = SettingsKeyTone.PRIMARY, size = LearnRunTheme.sizes.roundButton)
            Text(
                text = stringResource(R.string.settings_goal_measurement),
                style = LearnRunTheme.typography.title,
                color = colors.textPrimary,
                modifier = Modifier.weight(1f),
            )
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

/**
 * 머리 소품. 시간 고정은 분을 띄운 스톱워치, 거리 고정은 km를 띄운 결승 깃발이다(T198·T199).
 * 값이 비어도 단위는 넘긴다. 소품이 숫자 자리에 "–"를 그리고 단위를 그대로 보인다.
 */
@Composable
private fun goalObjectOf(goal: GoalUiState): SettingsObjectKind {
    val minutes = stringResource(R.string.settings_goal_unit_minutes)
    val km = stringResource(R.string.settings_goal_unit_km)
    return when (goal.axis?.fixedGoalAxis()) {
        Axis.DISTANCE, Axis.RECORD -> SettingsObjectKind.FinishFlag(goal.distanceKm, km)
        Axis.DURATION, Axis.WEIGHT, null -> SettingsObjectKind.Stopwatch(goal.durationMinutes, minutes)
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
