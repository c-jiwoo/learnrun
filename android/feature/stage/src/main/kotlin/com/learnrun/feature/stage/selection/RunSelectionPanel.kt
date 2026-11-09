package com.learnrun.feature.stage.selection

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.stage.model.ChallengeAvailability
import com.learnrun.core.domain.stage.model.ResolvedRunTarget
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.StageSelection
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.core.domain.stage.usecase.ResolveRunSelection
import com.learnrun.feature.stage.R
import com.learnrun.feature.stage.stageGoalText
import java.util.Locale
import kotlin.math.roundToInt
import com.learnrun.core.designsystem.R as DesignR

/**
 * 005 시작 화면 "오늘의 러닝" 카드 안에 들어가는 이번 러닝 안내(시안 218:2·219:2).
 * 카드 틀과 제목은 005 `TodayRunCard`가 그리고, 이 패널은 스테이지·목표 줄만 그린다.
 * 스테이지와 기록 도전은 홈에서 고른다(004 FR-019·FR-028, 2026-11-06). 여기서는 넘겨받은 스테이지를 읽기 전용으로 보이고,
 * 러닝 시간(거리)·목표 페이스·환산한 예상 거리(시간)를 스테이지 줄 아래 한 영역에 모아 보여 준다. 넘겨받은 기록 도전은 기록 유지로 바꾸는 버튼만 둔다.
 * 여정 마지막 단계를 깨 다음 목표를 기다리면 "다음 목표 정하기"([onSetNextGoal])를 두고, 도전 차례여도 기록 유지로 시작한다(FR-039, FR-044).
 */
@Composable
fun RunSelectionPanel(
    plan: TodayRunPlan,
    selection: RunSelection,
    onSelectionChange: (RunSelection) -> Unit,
    onSetNextGoal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.section),
    ) {
        if (plan.readiness != StageReadiness.READY) {
            Text(
                stringResource(R.string.stage_selection_locked),
                style = LearnRunTheme.typography.bodySmall,
                color = LearnRunTheme.colors.textSecondary,
                modifier = Modifier.testTag("stage_selection_locked"),
            )
        } else {
            ReadySelectionContent(plan, selection, onSelectionChange, onSetNextGoal)
        }
    }
}

@Composable
private fun ReadySelectionContent(
    plan: TodayRunPlan,
    selection: RunSelection,
    onSelectionChange: (RunSelection) -> Unit,
    onSetNextGoal: () -> Unit,
) {
    val colors = LearnRunTheme.colors
    val awaitingNextGoal = plan.challenge is ChallengeAvailability.AwaitingNextGoal
    // 다음 목표를 정하기 전에는 도전 대상이 없다. 넘겨받은 도전은 현재 단계 기록 유지로 바꿔 시작한다(FR-044).
    val challengeTurn =
        awaitingNextGoal &&
            (selection.kind == RunSlotKind.CHALLENGE || plan.nextSlotIndex == plan.weeklyFrequency)
    val maintenance = RunSelection(RunSlotKind.MAINTENANCE)
    LaunchedEffect(awaitingNextGoal, selection.kind) {
        if (awaitingNextGoal && selection.kind == RunSlotKind.CHALLENGE) onSelectionChange(maintenance)
    }
    val shown = if (awaitingNextGoal && selection.kind == RunSlotKind.CHALLENGE) maintenance else selection
    val target = ResolveRunSelection()(plan, shown).getOrNull()
    val challenge = shown.kind == RunSlotKind.CHALLENGE
    if (awaitingNextGoal) NextGoalContent(challengeTurn, onSetNextGoal)
    // 해석되지 않는 선택이어도 홈에서 넘겨받은 스테이지 번호는 그대로 보인다.
    val shownStage =
        target?.let { it.challengeStageNumber ?: it.selectedStageNumber }
            ?: (shown.stage as? StageSelection.Lower)?.stageNumber
            ?: plan.currentStageNumber
    InsetRow(
        label = stringResource(if (challenge) R.string.stage_selection_challenge_stage_label else R.string.stage_selection_stage_label),
        labelModifier = Modifier.testTag("stage_selection_stage_label"),
        hint =
            plan.currentStageNumber?.let { current ->
                {
                    Text(
                        stringResource(R.string.stage_current_stage, current),
                        style = LearnRunTheme.typography.caption,
                        color = colors.textSecondary,
                        modifier = Modifier.testTag("stage_selection_current_stage"),
                    )
                }
            },
    ) {
        shownStage?.let { StageValue(it, locked = challenge) }
    }
    if (target == null) {
        Text(
            stringResource(R.string.stage_selection_invalid),
            color = colors.textSecondary,
            style = LearnRunTheme.typography.bodySmall,
            modifier = Modifier.testTag("stage_selection_invalid"),
        )
    } else {
        TargetRows(target, plan.journey?.kind)
    }
    if (challenge) ChallengeSwitch(plan, onSelectionChange)
}

/** 넘겨받은 기록 도전을 기록 유지로 바꾸는 버튼. 다시 도전하려면 홈에서 고른다. */
@Composable
private fun ChallengeSwitch(
    plan: TodayRunPlan,
    onSelectionChange: (RunSelection) -> Unit,
) {
    val maintenance = RunSelection(RunSlotKind.MAINTENANCE)
    Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
        LearnRunKeycapButton(
            text = stringResource(R.string.stage_selection_to_maintenance),
            onClick = { onSelectionChange(maintenance) },
            enabled = ResolveRunSelection()(plan, maintenance).getOrNull() != null,
            style = LearnRunKeycapStyle.SECONDARY,
            modifier = Modifier.testTag("stage_selection_to_maintenance"),
        )
        Text(
            stringResource(R.string.stage_selection_challenge_change_hint),
            style = LearnRunTheme.typography.caption,
            color = LearnRunTheme.colors.textSecondary,
            modifier = Modifier.testTag("stage_selection_challenge_hint"),
        )
    }
}

/**
 * 이번 러닝 목표. 스테이지 줄 아래 한 영역에 러닝 시간(거리·목표 기록), 목표 페이스, 환산한 예상 거리(시간)를 한 줄씩 둔다.
 * 예상 값은 목표와 목표 페이스 범위로만 계산하며 저장하지 않는다. 기록 줄이기는 목표에 거리·시간이 다 있어 환산 줄을 두지 않는다.
 */
@Composable
private fun TargetRows(
    target: ResolvedRunTarget,
    kind: JourneyKind?,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val goalLabel =
        when (target.goal.axis) {
            Axis.DURATION -> R.string.stage_selection_goal_duration_label
            Axis.DISTANCE -> R.string.stage_selection_goal_distance_label
            Axis.RECORD -> R.string.stage_selection_goal_record_label
            Axis.WEIGHT -> error("체중 목표는 스테이지 목표가 아니다")
        }
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(LearnRunTheme.shapes.inset)
                .background(colors.field)
                .padding(horizontal = spacing.lg, vertical = spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        GoalLine(stringResource(goalLabel), AnnotatedString(stageGoalText(target.goal, kind)), colors.textPrimary, "stage_selection_goal")
        GoalLine(stringResource(R.string.stage_selection_pace_label), paceText(target), colors.primaryText, "stage_selection_pace")
        expectedLine(target)?.let { (label, value) ->
            GoalLine(stringResource(label), AnnotatedString(value), colors.textPrimary, "stage_selection_expected")
        }
    }
}

@Composable
private fun GoalLine(
    label: String,
    value: AnnotatedString,
    color: Color,
    tag: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = LearnRunTheme.typography.labelSmall, color = LearnRunTheme.colors.textStrong, modifier = Modifier.weight(1f))
        Text(value, style = LearnRunTheme.typography.numberMedium, color = color, modifier = Modifier.testTag(tag))
    }
}

@Composable
private fun paceText(target: ResolvedRunTarget): AnnotatedString {
    val time = LocalTimeFormatter.current
    val range =
        stringResource(
            R.string.stage_selection_pace_range,
            time.pace(target.paceRange.fastSecPerKm),
            time.pace(target.paceRange.slowSecPerKm),
        )
    val unit = stringResource(R.string.stage_selection_pace_unit)
    val unitStyle = LearnRunTheme.typography.caption.toSpanStyle()
    return buildAnnotatedString {
        append(range)
        withStyle(unitStyle) { append(unit) }
    }
}

/** 시간 목표는 목표 페이스 범위로 달렸을 때의 거리, 거리 목표는 걸리는 시간을 "약 a~b"로 환산한다. 같은 값이면 하나만 쓴다. */
@Composable
private fun expectedLine(target: ResolvedRunTarget): Pair<Int, String>? {
    val fast = target.paceRange.fastSecPerKm
    val slow = target.paceRange.slowSecPerKm
    return when (target.goal.axis) {
        Axis.DURATION -> {
            val seconds = requireNotNull(target.goal.durationMs) / MILLIS_PER_SECOND
            val low = kilometers(seconds / slow)
            val high = kilometers(seconds / fast)
            val text =
                if (low == high) {
                    stringResource(R.string.stage_selection_expected_km, low)
                } else {
                    stringResource(R.string.stage_selection_expected_km_range, low, high)
                }
            R.string.stage_selection_expected_distance_label to text
        }

        Axis.DISTANCE -> {
            val km = requireNotNull(target.goal.distanceMeters) / METERS_PER_KM
            val low = (km * fast / SECONDS_PER_MINUTE).roundToInt()
            val high = (km * slow / SECONDS_PER_MINUTE).roundToInt()
            val text =
                if (low == high) {
                    stringResource(R.string.stage_selection_expected_minutes, low)
                } else {
                    stringResource(R.string.stage_selection_expected_minutes_range, low, high)
                }
            R.string.stage_selection_expected_time_label to text
        }

        Axis.RECORD -> {
            null
        }

        Axis.WEIGHT -> {
            null
        }
    }
}

private fun kilometers(value: Double): String = String.format(Locale.KOREA, "%.1f", value)

private const val MILLIS_PER_SECOND = 1_000.0
private const val METERS_PER_KM = 1_000.0
private const val SECONDS_PER_MINUTE = 60.0

/** 시안의 안쪽 줄: 왼쪽에 라벨·설명, 오른쪽에 값. 스테이지·시간·페이스·예상 거리 줄이 모두 같은 모양이다. */
@Composable
private fun InsetRow(
    label: String,
    hint: (@Composable () -> Unit)?,
    labelModifier: Modifier = Modifier,
    value: @Composable () -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(LearnRunTheme.shapes.inset)
                .background(LearnRunTheme.colors.field)
                .padding(horizontal = spacing.lg, vertical = spacing.md),
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = LearnRunTheme.typography.labelSmall, color = LearnRunTheme.colors.textStrong, modifier = labelModifier)
            hint?.invoke()
        }
        value()
    }
}

/** 홈에서 넘겨받은 스테이지. 기록 도전은 자물쇠를 함께 보여 여기서 바꿀 수 없음을 나타낸다. */
@Composable
private fun StageValue(
    number: Int,
    locked: Boolean,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (locked) {
            Icon(
                painter = painterResource(DesignR.drawable.ic_lucide_lock),
                contentDescription = null,
                tint = LearnRunTheme.colors.textDisabled,
                modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
            )
        }
        Text(
            stringResource(R.string.stage_selection_stage_option, number),
            style = LearnRunTheme.typography.numberMedium,
            color = LearnRunTheme.colors.textPrimary,
            modifier = Modifier.testTag("stage_selection_stage"),
        )
    }
}

/** 여정 마지막 단계를 깬 뒤의 안내와 "다음 목표 정하기". 도전 차례면 기록 유지로 달린다는 말을 더한다. */
@Composable
private fun NextGoalContent(
    challengeTurn: Boolean,
    onSetNextGoal: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
        Text(
            stringResource(if (challengeTurn) R.string.stage_next_goal_challenge_turn else R.string.stage_max_reached),
            style = LearnRunTheme.typography.bodySmall,
            color = LearnRunTheme.colors.textSecondary,
            modifier = Modifier.testTag("stage_selection_next_goal_hint"),
        )
        LearnRunKeycapButton(
            text = stringResource(R.string.stage_set_next_goal),
            onClick = onSetNextGoal,
            style = LearnRunKeycapStyle.SECONDARY,
            modifier = Modifier.testTag("stage_selection_next_goal"),
        )
    }
}
