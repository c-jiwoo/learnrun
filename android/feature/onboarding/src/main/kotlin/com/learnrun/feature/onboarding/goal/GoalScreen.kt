package com.learnrun.feature.onboarding.goal

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunChoiceCard
import com.learnrun.core.designsystem.component.LearnRunChoiceChip
import com.learnrun.core.designsystem.component.LearnRunIconTile
import com.learnrun.core.designsystem.component.LearnRunRequirementTag
import com.learnrun.core.designsystem.component.LearnRunTextField
import com.learnrun.core.designsystem.component.diorama.FirstRunScene
import com.learnrun.core.designsystem.component.enterUp
import com.learnrun.core.designsystem.theme.IconTileColors
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.input.TextInputFilter
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.onboarding.GoalInputValidator
import com.learnrun.core.domain.onboarding.GoalValidationCode
import com.learnrun.core.domain.onboarding.GoalViolation
import com.learnrun.core.domain.onboarding.OnboardingRules
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.feature.onboarding.OnboardingFrame
import com.learnrun.feature.onboarding.OnboardingHeading
import com.learnrun.feature.onboarding.OnboardingNextButton
import com.learnrun.feature.onboarding.OnboardingNotice
import com.learnrun.feature.onboarding.R
import com.learnrun.core.designsystem.R as DesignR

object GoalTestTags {
    const val DURATION_INPUT = "onboarding_goal_duration"
    const val DISTANCE_INPUT = "onboarding_goal_distance"
    const val TARGET_DISTANCE = "onboarding_goal_target_distance"
    const val RECORD_MINUTES = "onboarding_goal_record_minutes"
    const val RECORD_SECONDS = "onboarding_goal_record_seconds"
    const val NEXT = "onboarding_goal_next"
    const val ERROR = "onboarding_goal_error"
    const val RECORD_SUGGESTION = "onboarding_goal_record_suggestion"
    const val RECORD_LEGACY = "onboarding_goal_record_legacy"
    const val REQUIRED = "onboarding_goal_required"
    const val OPTIONAL = "onboarding_goal_optional"
    const val MISSING = "onboarding_goal_missing"

    fun axis(axis: Axis) = "onboarding_goal_axis_${axis.name}"

    fun preset(meters: Double) = "onboarding_goal_preset_${kmText(meters)}"
}

/** "어떤 목표로 달릴까요?" 단계(T042·T181). 저장을 마치면 [onNext]로 주간 빈도로 넘어간다. */
@Composable
fun GoalRoute(
    viewModel: GoalViewModel,
    onNext: () -> Unit,
    onBack: (() -> Unit)? = null,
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
                changeTargetDistance = viewModel::changeTargetDistance,
            ),
        onBack = onBack,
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
    // 시간 고정의 최종 목표 거리. 온보딩과 설정(T182)이 넘긴다.
    val changeTargetDistance: (String) -> Unit = {},
    // 칸에서 초점이 빠질 때 단위를 맞춘다(019 research R19).
    val snapDuration: () -> Unit = {},
    val snapDistance: () -> Unit = {},
)

@Composable
fun GoalScreen(
    state: GoalUiState,
    actions: GoalActions,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
) {
    val spacing = LearnRunTheme.spacing
    val motion = LearnRunTheme.motion
    OnboardingFrame(
        step = OnboardingStep.GOAL,
        scene = FirstRunScene.GOAL,
        modifier = modifier,
        onBack = onBack,
        // 필수 칸(최종 목표를 넣었을 때의 고정값)이 비어 있을 때만 잠근다. 그 칸에는 "필수"와 이유가 보인다.
        bottomBar = {
            OnboardingNextButton(
                enabled = state.loaded && !state.saving && state.missingRequired() == null,
                tag = GoalTestTags.NEXT,
                onClick = actions.submit,
            )
        },
    ) {
        OnboardingHeading(title = stringResource(R.string.onboarding_goal_title), modifier = Modifier.enterUp())
        OnboardingGoalAxes(
            selected = state.axis,
            enabled = state.loaded,
            onSelect = actions.selectAxis,
            modifier = Modifier.enterUp(delayMillis = motion.staggerMillis),
        )
        AnimatedContent(
            targetState = state.axis?.fixedGoalAxis(),
            transitionSpec = { fadeIn(motion.medium.tween()) togetherWith fadeOut(motion.short.tween()) },
            label = "goalInput",
            modifier = Modifier.enterUp(delayMillis = motion.staggerMillis * 2),
        ) { axis ->
            // 고른 축의 설명은 카드 안 "더 멀리"·"더 빠르게"와 같은 말이라 따로 두지 않는다.
            GoalAxisInput(axis, state, actions)
        }
        if (state.saveFailed) {
            OnboardingNotice(stringResource(R.string.onboarding_save_failed))
        }
    }
}

/**
 * 고른 축의 목표 입력 카드. 고정값 칸과 선택 최종 목표 칸을 같이 받는다(FR-005). 설정 목표 화면(T182)도 같은 카드를 쓴다.
 * 온보딩은 측정 전이라 추천 기록을 보여 주지 않는다(FR-029).
 */
@Composable
internal fun GoalAxisInput(
    axis: Axis?,
    state: GoalUiState,
    actions: GoalActions,
) {
    val spacing = LearnRunTheme.spacing
    when (axis) {
        Axis.DURATION -> {
            LearnRunCard(
                Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = spacing.lg, vertical = spacing.section),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    OnboardingOptionalField(
                        title = R.string.onboarding_goal_duration_title,
                        value = state.durationMinutes,
                        onChange = actions.changeDuration,
                        placeholder = R.string.onboarding_goal_duration_placeholder,
                        unit = R.string.onboarding_goal_duration_unit,
                        help = R.string.onboarding_goal_duration_help,
                        requiredHelp = R.string.onboarding_goal_duration_help_required,
                        tag = GoalTestTags.DURATION_INPUT,
                        filter = DURATION_FILTER,
                        required = GoalRequiredField.DURATION in state.requiredFields(),
                        missing = state.missingRequired() == GoalRequiredField.DURATION,
                        missingText = R.string.onboarding_goal_error_fixed_duration_required,
                        onFocusLost = actions.snapDuration,
                    )
                    Spacer(Modifier.height(spacing.sm))
                    OnboardingOptionalField(
                        title = R.string.onboarding_goal_target_distance_title,
                        value = state.targetDistanceKm,
                        onChange = actions.changeTargetDistance,
                        placeholder = R.string.onboarding_goal_target_distance_placeholder,
                        unit = R.string.onboarding_goal_target_distance_unit,
                        help = R.string.onboarding_goal_target_distance_help,
                        tag = GoalTestTags.TARGET_DISTANCE,
                        decimal = true,
                        filter = TARGET_DISTANCE_FILTER,
                    )
                    GoalError(state)
                }
            }
        }

        Axis.DISTANCE, Axis.RECORD -> {
            LearnRunCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(spacing.md)) {
                    DistanceInput(state, actions)
                    RecordTimeInput(state, actions)
                    GoalError(state)
                }
            }
        }

        // 체중 줄이기는 목표로 고르지 않는다.
        Axis.WEIGHT, null -> {
            GoalError(state)
        }
    }
}

/** 온보딩 목표 축 카드. 시간 고정·거리 고정 두 개를 한 줄에 놓는다(2026-11-09, FR-004). 기록·체중 줄이기는 고르지 않는다. */
@Composable
private fun OnboardingGoalAxes(
    selected: Axis?,
    enabled: Boolean,
    onSelect: (Axis) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LearnRunTheme.spacing
    Column(modifier = modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(spacing.md)) {
        GoalViewModel.FIXED_GOAL_AXES.chunked(ONBOARDING_AXIS_COLUMNS).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                row.forEach { axis ->
                    OnboardingAxisCard(
                        axis = axis,
                        selected = selected?.fixedGoalAxis() == axis,
                        enabled = enabled,
                        onClick = { onSelect(axis) },
                        modifier = Modifier.weight(1f).testTag(GoalTestTags.axis(axis)),
                    )
                }
            }
        }
    }
}

/** 축 카드 하나: 축 아이콘 타일, 이름, 한 줄 설명. 고른 카드는 [LearnRunChoiceCard]의 면 색과 테두리로만 구분한다. */
@Composable
private fun OnboardingAxisCard(
    axis: Axis,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    LearnRunChoiceCard(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        contentPadding = PaddingValues(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = spacing.sm, vertical = spacing.md),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            LearnRunIconTile(icon = axis.icon(), colors = axis.tileColors())
            Text(
                text = stringResource(axis.cardLabel()),
                style = LearnRunTheme.typography.label,
                color =
                    when {
                        !enabled -> colors.textDisabled
                        selected -> colors.primaryText
                        else -> colors.textPrimary
                    },
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
            Text(
                text = stringResource(axis.cardDescription()),
                style = LearnRunTheme.typography.caption,
                color = if (enabled) colors.textSecondary else colors.textDisabled,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * 시간 고정 입력 한 칸(Figma 208): "고정 시간 · 선택" 머리, 칸 안 단위, 아래 도움말. 고정 시간과 목표 거리가 같이 쓴다.
 * [required]면 머리 알약이 "필수"로 바뀌고 도움말은 비울 때의 기본값을 뺀 [requiredHelp]로 바꾼다. [missing]이면 도움말 대신
 * [missingText]를 주의 색으로 보인다(019 FR-005).
 * [filter]는 입력 순간 범위·자릿수를 막고, [onFocusLost]는 초점이 빠질 때 단위를 맞춘다.
 */
@Composable
private fun OnboardingOptionalField(
    @StringRes title: Int,
    value: String,
    onChange: (String) -> Unit,
    @StringRes placeholder: Int,
    @StringRes unit: Int,
    @StringRes help: Int,
    tag: String,
    filter: TextInputFilter,
    decimal: Boolean = false,
    required: Boolean = false,
    @StringRes requiredHelp: Int = help,
    missing: Boolean = false,
    @StringRes missingText: Int? = null,
    onFocusLost: () -> Unit = {},
) {
    FieldHeader(title, required)
    LearnRunTextField(
        value = value,
        onValueChange = onChange,
        placeholder = stringResource(placeholder),
        suffix = stringResource(unit),
        isError = missing,
        inputFilter = filter,
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
        modifier =
            Modifier
                .fillMaxWidth()
                .snapOnFocusLost(onFocusLost)
                .fieldName(stringResource(title))
                .testTag(tag),
        minHeight = LearnRunTheme.sizes.touchTarget,
    )
    when {
        missing && missingText != null -> MissingText(missingText)
        required -> Hint(requiredHelp)
        else -> Hint(help)
    }
}

/** 칸 이름과 "필수/선택" 알약. */
@Composable
private fun FieldHeader(
    @StringRes title: Int,
    required: Boolean,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = stringResource(title),
            style = LearnRunTheme.typography.label,
            color = LearnRunTheme.colors.textPrimary,
            modifier = Modifier.weight(1f),
        )
        LearnRunRequirementTag(
            text = stringResource(if (required) R.string.onboarding_goal_required else R.string.onboarding_goal_optional),
            required = required,
            compact = true,
            modifier = Modifier.testTag(if (required) GoalTestTags.REQUIRED else GoalTestTags.OPTIONAL),
        )
    }
}

@Composable
private fun MissingText(
    @StringRes text: Int,
) {
    Text(
        text = stringResource(text),
        style = LearnRunTheme.typography.caption,
        color = LearnRunTheme.colors.cautionText,
        modifier = Modifier.testTag(GoalTestTags.MISSING),
    )
}

/** 칸에 초점이 있다가 빠질 때 한 번 [onFocusLost]를 부른다. 처음 그릴 때(초점 없음)는 부르지 않는다. */
private fun Modifier.snapOnFocusLost(onFocusLost: () -> Unit): Modifier =
    composed {
        var focused by remember { mutableStateOf(false) }
        onFocusChanged { state ->
            if (focused && !state.isFocused) onFocusLost()
            focused = state.isFocused
        }
    }

@Composable
internal fun GoalError(state: GoalUiState) {
    state.violations.firstOrNull()?.let {
        Text(
            text = stringResource(errorText(it, state)),
            color = LearnRunTheme.colors.cautionText,
            style = LearnRunTheme.typography.bodySmall,
            modifier = Modifier.testTag(GoalTestTags.ERROR),
        )
    }
}

@Composable
private fun DistanceInput(
    state: GoalUiState,
    actions: GoalActions,
) {
    val missing = state.missingRequired() == GoalRequiredField.DISTANCE
    val required = GoalRequiredField.DISTANCE in state.requiredFields()
    // 거리 프리셋은 입력 칸 바로 아래에 붙인다.
    Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
        FieldHeader(R.string.onboarding_goal_distance_label, required = required)
        NumberField(
            value = state.distanceKm,
            onChange = actions.changeDistance,
            placeholder = R.string.onboarding_goal_distance_placeholder,
            unit = R.string.onboarding_goal_distance_unit,
            name = R.string.onboarding_goal_distance_label,
            tag = GoalTestTags.DISTANCE_INPUT,
            filter = DISTANCE_FILTER,
            decimal = true,
            isError = missing,
            modifier = Modifier.fillMaxWidth().snapOnFocusLost(actions.snapDistance),
        )
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm),
        ) {
            SHOWN_DISTANCE_PRESETS.forEach { meters ->
                LearnRunChoiceChip(
                    text = presetLabel(meters),
                    selected = state.distanceKm == kmText(meters),
                    onClick = { actions.choosePreset(meters) },
                    modifier = Modifier.testTag(GoalTestTags.preset(meters)),
                )
            }
        }
    }
    when {
        missing -> MissingText(R.string.onboarding_goal_error_fixed_distance_required)
        required -> Hint(R.string.onboarding_goal_distance_hint_required)
        else -> Hint(R.string.onboarding_goal_distance_hint)
    }
}

@Composable
private fun RecordTimeInput(
    state: GoalUiState,
    actions: GoalActions,
) {
    // 목표 기록은 분 단위로만 받는다. 저장돼 있던 초는 분을 고치면 지운다(FR-008).
    // 시간 고정의 목표 거리처럼 칸 이름 옆 "선택" 알약과 칸 안 단위로 그린다. 목표 기록은 필수가 되지 않는다.
    Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
        FieldHeader(R.string.onboarding_goal_record_label, required = false)
        NumberField(
            value = state.recordMinutes,
            onChange = {
                actions.changeRecordMinutes(it)
                actions.changeRecordSeconds("")
            },
            placeholder = R.string.onboarding_goal_record_placeholder,
            unit = R.string.onboarding_goal_record_unit,
            name = R.string.onboarding_goal_record_label,
            tag = GoalTestTags.RECORD_MINUTES,
            filter = RECORD_MINUTES_FILTER,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    // 예전에 초까지 저장한 목표 기록은 칸에 분만 보이므로 저장된 값을 그대로 한 줄 더 보여 준다.
    val legacySeconds = state.recordSeconds.toIntOrNull()?.takeIf { it > 0 }
    if (legacySeconds != null) {
        Text(
            text = stringResource(R.string.onboarding_goal_record_legacy, state.recordMinutes.toIntOrNull() ?: 0, legacySeconds),
            style = LearnRunTheme.typography.caption,
            color = LearnRunTheme.colors.textSecondary,
            modifier = Modifier.testTag(GoalTestTags.RECORD_LEGACY),
        )
    }
}

/**
 * 숫자 입력 칸. 칸 이름은 칸 위 [FieldHeader]가 그리므로, 칸에는 접근성 이름으로 [name]을 붙여 화면 낭독기가
 * "목표 기록, 30 분, 편집 상자"처럼 무엇을 넣는 칸인지 읽게 한다.
 */
@Composable
private fun NumberField(
    value: String,
    onChange: (String) -> Unit,
    @StringRes name: Int,
    tag: String,
    filter: TextInputFilter,
    modifier: Modifier = Modifier,
    @StringRes placeholder: Int? = null,
    @StringRes unit: Int? = null,
    decimal: Boolean = false,
    isError: Boolean = false,
) {
    LearnRunTextField(
        value = value,
        onValueChange = onChange,
        placeholder = placeholder?.let { stringResource(it) },
        suffix = unit?.let { stringResource(it) },
        isError = isError,
        inputFilter = filter,
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
        modifier = modifier.fieldName(stringResource(name)).testTag(tag),
    )
}

/** 칸 위에 따로 그린 칸 이름을 입력 칸의 접근성 이름으로 붙인다. */
private fun Modifier.fieldName(name: String): Modifier = semantics { contentDescription = name }

@Composable
private fun Hint(
    @StringRes text: Int,
) {
    Text(text = stringResource(text), style = LearnRunTheme.typography.caption, color = LearnRunTheme.colors.textSecondary)
}

@Composable
private fun presetLabel(meters: Double): String =
    when (meters) {
        21_097.5 -> stringResource(R.string.onboarding_goal_preset_half)
        42_195.0 -> stringResource(R.string.onboarding_goal_preset_full)
        else -> stringResource(R.string.onboarding_goal_preset_km, kmText(meters))
    }

// 거리 프리셋. 1km·3km는 목표로 고르기에 짧아 버튼에서 빼고, 직접 입력으로는 받는다.
private val SHOWN_DISTANCE_PRESETS = OnboardingRules.DISTANCE_PRESETS_METERS.filter { it >= 5_000.0 }

// 온보딩 목표 카드는 시간 고정·거리 고정 두 개를 한 줄에 놓는다.
private const val ONBOARDING_AXIS_COLUMNS = 2

// 축 아이콘은 설정 목표 화면과 같다.
@DrawableRes
private fun Axis.icon(): Int =
    when (this) {
        Axis.DURATION -> DesignR.drawable.ic_lucide_timer
        Axis.DISTANCE -> DesignR.drawable.ic_lucide_route
        Axis.RECORD -> DesignR.drawable.ic_lucide_zap
        Axis.WEIGHT -> DesignR.drawable.ic_lucide_scale
    }

@Composable
private fun Axis.tileColors(): IconTileColors =
    when (this) {
        Axis.DURATION -> LearnRunTheme.colors.tileBlue
        Axis.DISTANCE -> LearnRunTheme.colors.tileGreen
        Axis.RECORD -> LearnRunTheme.colors.tileAmber
        Axis.WEIGHT -> LearnRunTheme.colors.tileViolet
    }

// 온보딩 카드는 시간 고정·거리 고정만 그린다. 기록 줄이기는 거리 고정으로 보여 준다([fixedGoalAxis]).
@StringRes
private fun Axis.cardLabel(): Int =
    when (this) {
        Axis.DURATION -> R.string.onboarding_goal_card_duration
        Axis.DISTANCE, Axis.RECORD -> R.string.onboarding_goal_card_distance
        Axis.WEIGHT -> R.string.onboarding_goal_axis_weight
    }

@StringRes
private fun Axis.cardDescription(): Int =
    when (this) {
        Axis.DISTANCE, Axis.RECORD -> R.string.onboarding_goal_card_distance_desc
        Axis.DURATION, Axis.WEIGHT -> R.string.onboarding_goal_card_duration_desc
    }

@StringRes
internal fun Axis.label(): Int =
    when (this) {
        Axis.DURATION -> R.string.onboarding_goal_axis_duration
        Axis.DISTANCE -> R.string.onboarding_goal_axis_distance
        Axis.RECORD -> R.string.onboarding_goal_axis_record
        Axis.WEIGHT -> R.string.onboarding_goal_axis_weight
    }

// 온보딩 목표 위반 문구. 시간 고정 목표 거리(goal.distanceMeters)는 기록과 같은 코드라 필드로 가른다.
@StringRes
private fun errorText(
    violation: GoalViolation,
    state: GoalUiState,
): Int =
    when (violation.code) {
        GoalValidationCode.DURATION_OUT_OF_RANGE -> {
            R.string.onboarding_goal_error_duration_range
        }

        GoalValidationCode.DURATION_STEP_MISMATCH -> {
            R.string.onboarding_goal_error_duration_step
        }

        GoalValidationCode.DISTANCE_OUT_OF_RANGE -> {
            R.string.onboarding_goal_error_distance_range
        }

        GoalValidationCode.DISTANCE_STEP_MISMATCH -> {
            R.string.onboarding_goal_error_distance_step
        }

        GoalValidationCode.TARGET_TIME_OUT_OF_RANGE -> {
            when {
                violation.field != TARGET_DISTANCE_FIELD -> targetTimeErrorText(state.fixedGoalTargetTimeTooSlow())
                state.targetDistanceTooShort() -> R.string.onboarding_goal_error_target_distance_too_short
                else -> R.string.onboarding_goal_error_target_distance_world_record
            }
        }

        GoalInputValidator.FIXED_VALUE_REQUIRED -> {
            if (violation.field == TARGET_DISTANCE_FIELD) {
                R.string.onboarding_goal_error_fixed_distance_required
            } else {
                R.string.onboarding_goal_error_fixed_duration_required
            }
        }

        else -> {
            R.string.onboarding_save_failed
        }
    }

// 시간 고정에서는 목표 거리, 거리 고정에서는 고정 거리 칸이다. 목표 기록 위반은 goal.targetTimeMs다.
private const val TARGET_DISTANCE_FIELD = "goal.distanceMeters"

/** 목표 기록 위반 문구. 1km당 상한보다 느리면 상한 안내, 아니면 세계 기록 안내다(FR-008, AS7). 설정 화면도 같이 쓴다. */
@StringRes
internal fun targetTimeErrorText(tooSlow: Boolean): Int =
    if (tooSlow) R.string.onboarding_goal_error_target_time_too_slow else R.string.onboarding_goal_error_target_time_world_record

@Preview(name = "목표 · 시간 고름", widthDp = 390, heightDp = 1000)
@Composable
private fun GoalScreenPreview() {
    LearnRunTheme {
        GoalScreen(
            state = GoalUiState(loaded = true, axis = Axis.DURATION),
            actions = GoalActions({}, {}, {}, {}, {}, {}, {}),
        )
    }
}

@Preview(name = "목표 · 시간 고정 + 목표 거리", widthDp = 390, heightDp = 1100)
@Composable
private fun GoalScreenDurationTargetPreview() {
    LearnRunTheme {
        GoalScreen(
            state = GoalUiState(loaded = true, axis = Axis.DURATION, durationMinutes = "30", targetDistanceKm = "5.5"),
            actions = GoalActions({}, {}, {}, {}, {}, {}, {}),
        )
    }
}

@Preview(name = "목표 · 거리 고정 + 목표 기록", widthDp = 390, heightDp = 1200)
@Composable
private fun GoalScreenDistancePreview() {
    LearnRunTheme {
        GoalScreen(
            state = GoalUiState(loaded = true, axis = Axis.DISTANCE, distanceKm = "5", recordMinutes = "28"),
            actions = GoalActions({}, {}, {}, {}, {}, {}, {}),
        )
    }
}

@Preview(name = "목표 · 고정값 없이 최종 목표만", widthDp = 390, heightDp = 1200)
@Composable
private fun GoalScreenFixedRequiredPreview() {
    LearnRunTheme {
        GoalScreen(
            state =
                GoalUiState(
                    loaded = true,
                    axis = Axis.DISTANCE,
                    recordMinutes = "28",
                    violations = listOf(GoalViolation(GoalInputValidator.FIXED_VALUE_REQUIRED, TARGET_DISTANCE_FIELD)),
                ),
            actions = GoalActions({}, {}, {}, {}, {}, {}, {}),
        )
    }
}
