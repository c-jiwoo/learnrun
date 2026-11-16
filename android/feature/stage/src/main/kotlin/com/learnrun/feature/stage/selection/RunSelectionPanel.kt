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

/** 이번 러닝 목표 줄. 홈 단계 시트와 같은 [StageGoalRows]를 쓴다. */
@Composable
private fun TargetRows(
    target: ResolvedRunTarget,
    kind: JourneyKind?,
) {
    // 러닝 시간 줄 라벨이 이미 있어 버티기 값은 "쉬지 않고" 없이 시간만 쓴다(2026-11-16).
    StageGoalRows(target.goal, target.paceRange, kind, plainHold = true)
}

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
