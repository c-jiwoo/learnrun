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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunChoiceCard
import com.learnrun.core.designsystem.component.LearnRunChoiceChip
import com.learnrun.core.designsystem.component.LearnRunIconTile
import com.learnrun.core.designsystem.component.LearnRunRadioMark
import com.learnrun.core.designsystem.component.LearnRunTextField
import com.learnrun.core.designsystem.component.LearnRunTextLink
import com.learnrun.core.designsystem.component.diorama.FirstRunScene
import com.learnrun.core.designsystem.component.diorama.MiniIslandTile
import com.learnrun.core.designsystem.component.enterUp
import com.learnrun.core.designsystem.theme.IconTileColors
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.onboarding.GoalChangePlanner
import com.learnrun.core.domain.onboarding.GoalValidationCode
import com.learnrun.core.domain.onboarding.GoalViolation
import com.learnrun.core.domain.onboarding.OnboardingRules
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.feature.onboarding.OnboardingFrame
import com.learnrun.feature.onboarding.OnboardingHeading
import com.learnrun.feature.onboarding.OnboardingNextButton
import com.learnrun.feature.onboarding.OnboardingNotice
import com.learnrun.feature.onboarding.R
import java.time.LocalDate
import com.learnrun.core.designsystem.R as DesignR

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
                changeCurrentWeight = viewModel::changeCurrentWeight,
                changeTargetWeight = viewModel::changeTargetWeight,
                changePeriodWeeks = viewModel::changePeriodWeeks,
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
    // 체중 줄이기 입력(US4). 설정처럼 체중 칸을 쓰지 않는 곳은 비워 둔다.
    val changeCurrentWeight: (String) -> Unit = {},
    val changeTargetWeight: (String) -> Unit = {},
    val changePeriodWeeks: (String) -> Unit = {},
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
        bottomBar = { OnboardingNextButton(enabled = state.loaded && !state.saving, tag = GoalTestTags.NEXT, onClick = actions.submit) },
    ) {
        OnboardingHeading(title = stringResource(R.string.onboarding_goal_title), modifier = Modifier.enterUp())
        OnboardingGoalAxes(
            selected = state.axis,
            enabled = state.loaded,
            onSelect = actions.selectAxis,
            modifier = Modifier.enterUp(delayMillis = motion.staggerMillis),
        )
        AnimatedContent(
            targetState = state.axis,
            transitionSpec = { fadeIn(motion.medium.tween()) togetherWith fadeOut(motion.short.tween()) },
            label = "goalInput",
            modifier = Modifier.enterUp(delayMillis = motion.staggerMillis * 2),
        ) { axis ->
            Column(verticalArrangement = Arrangement.spacedBy(spacing.md)) {
                if (axis != null) AxisHowTo(axis)
                GoalAxisInput(axis, state, actions)
            }
        }
        if (state.saveFailed) {
            OnboardingNotice(stringResource(R.string.onboarding_save_failed))
        }
    }
}

/** 고른 축이 목표를 어떻게 이루는지 한 줄로 알려 준다. */
@Composable
private fun AxisHowTo(axis: Axis) {
    Text(
        text = stringResource(axis.howTo()),
        style = LearnRunTheme.typography.bodySmall,
        color = LearnRunTheme.colors.textSecondary,
        modifier = Modifier.padding(horizontal = LearnRunTheme.spacing.sm),
    )
}

/** 고른 축의 온보딩 입력 카드. */
@Composable
private fun GoalAxisInput(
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
                    OnboardingDurationInput(state, actions)
                    GoalError(state)
                }
            }
        }

        Axis.DISTANCE, Axis.RECORD -> {
            LearnRunCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(spacing.md)) {
                    GoalInputs(state, actions, recordSuggestionMs = null, onUseSuggestion = {})
                    GoalError(state)
                }
            }
        }

        Axis.WEIGHT -> {
            LearnRunCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(spacing.md)) {
                    WeightGoalSection(
                        state = state.weight,
                        onCurrentChange = actions.changeCurrentWeight,
                        onTargetChange = actions.changeTargetWeight,
                        onPeriodChange = actions.changePeriodWeeks,
                    )
                }
            }
        }

        null -> {
            GoalError(state)
        }
    }
}

/** 온보딩 목표 축 카드 2×2. 시간·거리·기록 줄이기·체중 줄이기 순서다. */
@Composable
private fun OnboardingGoalAxes(
    selected: Axis?,
    enabled: Boolean,
    onSelect: (Axis) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LearnRunTheme.spacing
    Column(modifier = modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(spacing.md)) {
        ONBOARDING_AXES.chunked(ONBOARDING_AXIS_COLUMNS).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                row.forEach { axis ->
                    OnboardingAxisCard(
                        axis = axis,
                        selected = selected == axis,
                        enabled = enabled,
                        onClick = { onSelect(axis) },
                        modifier = Modifier.weight(1f).testTag(GoalTestTags.axis(axis)),
                    )
                }
            }
        }
    }
}

/** 축 카드 하나: 축 아이콘 타일과 이름. 고른 카드는 [LearnRunChoiceCard]의 면 색과 테두리로만 구분한다. */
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
        }
    }
}

/** 온보딩 목표 시간 입력(Figma 208): "목표 시간 · 선택" 머리, 칸 안 단위, 아래 도움말. */
@Composable
private fun OnboardingDurationInput(
    state: GoalUiState,
    actions: GoalActions,
) {
    val colors = LearnRunTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = stringResource(R.string.onboarding_goal_duration_title),
            style = LearnRunTheme.typography.label,
            color = colors.textPrimary,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = stringResource(R.string.onboarding_goal_optional),
            style = LearnRunTheme.typography.micro,
            color = colors.textSecondary,
            modifier =
                Modifier
                    .clip(LearnRunTheme.shapes.pill)
                    .background(colors.surfaceSunken)
                    .padding(horizontal = LearnRunTheme.spacing.sm, vertical = LearnRunTheme.spacing.xxs),
        )
    }
    LearnRunTextField(
        value = state.durationMinutes,
        onValueChange = actions.changeDuration,
        placeholder = stringResource(R.string.onboarding_goal_duration_placeholder),
        suffix = stringResource(R.string.onboarding_goal_duration_unit),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth().testTag(GoalTestTags.DURATION_INPUT),
        minHeight = LearnRunTheme.sizes.touchTarget,
    )
    Hint(R.string.onboarding_goal_duration_help)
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
    GoalAxisChoices(state, actions)
    GoalInputs(state, actions, recordSuggestionMs, onUseSuggestion)
    GoalError(state)
}

/** 목표 축 카드. 두 칸씩 놓고, 카드 머리에 축마다 다른 지형의 미니 섬을 그린다. */
@Composable
private fun GoalAxisChoices(
    state: GoalUiState,
    actions: GoalActions,
) {
    val spacing = LearnRunTheme.spacing
    Column(modifier = Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(spacing.md)) {
        GoalViewModel.RUNNING_AXES.chunked(AXIS_COLUMNS).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
                row.forEach { axis ->
                    GoalAxisCard(
                        axis = axis,
                        selected = state.axis == axis,
                        enabled = state.loaded,
                        onClick = { actions.selectAxis(axis) },
                        modifier = Modifier.weight(1f).testTag(GoalTestTags.axis(axis)),
                    )
                }
                repeat(AXIS_COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun GoalAxisCard(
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
        Column {
            MiniIslandTile(
                zone = axis.zone(),
                fullSky = true,
                modifier = Modifier.fillMaxWidth().height(LearnRunTheme.sizes.choiceTile),
            )
            Text(
                text = stringResource(axis.label()),
                style = LearnRunTheme.typography.title,
                color =
                    when {
                        !enabled -> colors.textDisabled
                        selected -> colors.primaryText
                        else -> colors.textPrimary
                    },
                modifier = Modifier.padding(horizontal = spacing.md, vertical = spacing.md),
            )
        }
        LearnRunRadioMark(selected = selected, modifier = Modifier.align(Alignment.TopEnd).padding(spacing.sm))
    }
}

/** 고른 축의 입력 칸. */
@Composable
private fun GoalInputs(
    state: GoalUiState,
    actions: GoalActions,
    recordSuggestionMs: Long?,
    onUseSuggestion: () -> Unit,
) {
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
}

@Composable
private fun GoalError(state: GoalUiState) {
    state.violations.firstOrNull()?.let {
        Text(
            text = stringResource(errorText(it.code)),
            color = LearnRunTheme.colors.cautionText,
            style = LearnRunTheme.typography.bodySmall,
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
        placeholder = R.string.onboarding_goal_duration_placeholder,
        tag = GoalTestTags.DURATION_INPUT,
        modifier = Modifier.fillMaxWidth(),
    )
    Hint(R.string.onboarding_goal_duration_hint)
}

@Composable
private fun DistanceInput(
    state: GoalUiState,
    actions: GoalActions,
    required: Boolean,
) {
    // 거리 프리셋은 입력 칸 바로 아래에 붙인다.
    Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
        NumberField(
            value = state.distanceKm,
            onChange = actions.changeDistance,
            label = R.string.onboarding_goal_distance_label,
            placeholder = R.string.onboarding_goal_distance_placeholder,
            tag = GoalTestTags.DISTANCE_INPUT,
            decimal = true,
            modifier = Modifier.fillMaxWidth(),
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
    Hint(if (required) R.string.onboarding_goal_distance_hint_required else R.string.onboarding_goal_distance_hint)
}

@Composable
private fun RecordTimeInput(
    state: GoalUiState,
    actions: GoalActions,
    suggestionMs: Long?,
    onUseSuggestion: () -> Unit,
) {
    // 목표 기록은 분 단위로만 받는다. 저장돼 있던 초는 분을 고치면 지운다.
    NumberField(
        value = state.recordMinutes,
        onChange = {
            actions.changeRecordMinutes(it)
            actions.changeRecordSeconds("")
        },
        label = R.string.onboarding_goal_record_label,
        placeholder = R.string.onboarding_goal_record_placeholder,
        tag = GoalTestTags.RECORD_MINUTES,
        modifier = Modifier.fillMaxWidth(),
    )
    Hint(R.string.onboarding_goal_record_hint)
    suggestionMs?.let { ms ->
        val seconds = ms / 1_000
        LearnRunTextLink(
            text = stringResource(R.string.settings_goal_record_suggestion, seconds / 60, seconds % 60),
            onClick = onUseSuggestion,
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
    @StringRes placeholder: Int? = null,
    decimal: Boolean = false,
) {
    LearnRunTextField(
        value = value,
        onValueChange = onChange,
        label = stringResource(label),
        placeholder = placeholder?.let { stringResource(it) },
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
        modifier = modifier.testTag(tag),
    )
}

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

// 목표 축 카드는 두 칸씩 놓는다.
private const val AXIS_COLUMNS = 2

// 온보딩 목표 카드는 두 칸씩 놓는다. 네 칸을 한 줄에 두면 "기록 줄이기"가 들어가지 않는다.
private const val ONBOARDING_AXIS_COLUMNS = 2

// 온보딩 목표 카드 순서.
private val ONBOARDING_AXES = listOf(Axis.DURATION, Axis.DISTANCE, Axis.RECORD, Axis.WEIGHT)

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

@StringRes
private fun Axis.cardLabel(): Int =
    when (this) {
        Axis.DURATION -> R.string.onboarding_goal_card_duration
        Axis.DISTANCE -> R.string.onboarding_goal_card_distance
        Axis.RECORD -> R.string.onboarding_goal_card_record
        Axis.WEIGHT -> R.string.onboarding_goal_axis_weight
    }

// 고른 축 아래 설명. 고른 축이 스테이지(004)에서 늘릴 축이 된다.
@StringRes
private fun Axis.howTo(): Int =
    when (this) {
        Axis.DURATION -> R.string.onboarding_goal_howto_duration
        Axis.DISTANCE -> R.string.onboarding_goal_howto_distance
        Axis.RECORD -> R.string.onboarding_goal_howto_record
        Axis.WEIGHT -> R.string.onboarding_goal_howto_weight
    }

@StringRes
internal fun Axis.label(): Int =
    when (this) {
        Axis.DURATION -> R.string.onboarding_goal_axis_duration
        Axis.DISTANCE -> R.string.onboarding_goal_axis_distance
        Axis.RECORD -> R.string.onboarding_goal_axis_record
        Axis.WEIGHT -> R.string.onboarding_goal_axis_weight
    }

// 축 카드 머리의 미니 섬 지형: 시간은 강변, 거리는 바다, 기록은 협곡, 체중은 하늘이다.
private fun Axis.zone(): Int =
    when (this) {
        Axis.DURATION -> 1
        Axis.DISTANCE -> 3
        Axis.RECORD -> 5
        Axis.WEIGHT -> 8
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

@Preview(name = "목표 · 기록 줄이기", widthDp = 390, heightDp = 1200)
@Composable
private fun GoalScreenRecordPreview() {
    LearnRunTheme {
        GoalScreen(
            state = GoalUiState(loaded = true, axis = Axis.RECORD, distanceKm = "5"),
            actions = GoalActions({}, {}, {}, {}, {}, {}, {}),
        )
    }
}

@Preview(name = "목표 · 체중 줄이기 빈 칸", widthDp = 390, heightDp = 1200)
@Composable
private fun GoalScreenWeightPreview() {
    LearnRunTheme {
        GoalScreen(
            state = GoalUiState(loaded = true, axis = Axis.WEIGHT),
            actions = GoalActions({}, {}, {}, {}, {}, {}, {}),
        )
    }
}

@Preview(name = "목표 · 체중 줄이기 기본값과 경고", widthDp = 390, heightDp = 1200)
@Composable
private fun GoalScreenWeightWarningPreview() {
    LearnRunTheme {
        GoalScreen(
            state =
                GoalUiState(
                    loaded = true,
                    axis = Axis.WEIGHT,
                    weight =
                        WeightGoalUiState(
                            loaded = true,
                            currentKg = "69.8",
                            targetKg = "60",
                            periodWeeks = "4",
                            defaultMeasuredOn = LocalDate.of(2026, 10, 28),
                            warningShown = true,
                        ),
                ),
            actions = GoalActions({}, {}, {}, {}, {}, {}, {}),
        )
    }
}

@Preview(name = "목표 · 체중 줄이기 현재 체중 누락", widthDp = 390, heightDp = 1200)
@Composable
private fun GoalScreenWeightErrorPreview() {
    LearnRunTheme {
        GoalScreen(
            state =
                GoalUiState(
                    loaded = true,
                    axis = Axis.WEIGHT,
                    weight =
                        WeightGoalUiState(
                            loaded = true,
                            targetKg = "63",
                            violations = listOf(GoalViolation(GoalValidationCode.CURRENT_WEIGHT_REQUIRED, "currentWeightKg")),
                        ),
                ),
            actions = GoalActions({}, {}, {}, {}, {}, {}, {}),
        )
    }
}
