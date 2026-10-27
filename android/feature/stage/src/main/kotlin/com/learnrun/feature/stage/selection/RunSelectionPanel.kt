package com.learnrun.feature.stage.selection

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.component.LearnRunSegmentOption
import com.learnrun.core.designsystem.component.LearnRunSegmentStyle
import com.learnrun.core.designsystem.component.LearnRunSegmented
import com.learnrun.core.designsystem.component.LearnRunSwitch
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.stage.model.ChallengeAvailability
import com.learnrun.core.domain.stage.model.IntervalStyle
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.StageSelection
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.core.domain.stage.usecase.ResolveRunSelection
import com.learnrun.feature.stage.R
import com.learnrun.feature.stage.runKindText
import com.learnrun.feature.stage.stageGoalText
import com.learnrun.core.designsystem.R as DesignR

/**
 * 005 시작 화면 "오늘의 달리기" 카드 안에 들어가는 달리기 종류·단계 선택(시안 218:2·219:2).
 * 카드 틀과 제목은 005 `TodayRunCard`가 그리고, 이 패널은 종류 세그먼트·단계·목표 줄만 그린다.
 */
@Composable
fun RunSelectionPanel(
    plan: TodayRunPlan,
    selection: RunSelection,
    onSelectionChange: (RunSelection) -> Unit,
    onReassess: () -> Unit,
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
            ReadySelectionContent(plan, selection, onSelectionChange, onReassess)
        }
    }
}

@Composable
private fun ReadySelectionContent(
    plan: TodayRunPlan,
    selection: RunSelection,
    onSelectionChange: (RunSelection) -> Unit,
    onReassess: () -> Unit,
) {
    val colors = LearnRunTheme.colors
    val resolve = ResolveRunSelection()
    val target = resolve(plan, selection).getOrNull()
    val maxStage = plan.challenge == ChallengeAvailability.MaxStageReached
    // 인터벌은 기록 유지 자리를 채우는 방식이라 종류 세그먼트가 아니라 기록 유지 아래 켜고 끄는 줄로 둔다(004).
    val kinds = if (maxStage) listOf(RunSlotKind.MAINTENANCE) else listOf(RunSlotKind.MAINTENANCE, RunSlotKind.CHALLENGE)
    val selectedKind = if (target?.kind == RunSlotKind.INTERVAL) RunSlotKind.MAINTENANCE else target?.kind
    LearnRunSegmented(
        options =
            kinds.map { kind ->
                LearnRunSegmentOption(
                    label = runKindText(kind),
                    enabled = resolve(plan, RunSelection(kind)).getOrNull() != null,
                    testTag = "stage_selection_${kind.name.lowercase()}",
                )
            },
        selectedIndex = kinds.indexOf(selectedKind).takeIf { it >= 0 },
        onSelect = { onSelectionChange(RunSelection(kinds[it])) },
        style = LearnRunSegmentStyle.PRIMARY,
    )
    if (selection.kind != RunSlotKind.CHALLENGE) {
        val intervalSelected = selection.kind == RunSlotKind.INTERVAL
        val toggledSelection = selection.copy(kind = if (intervalSelected) RunSlotKind.MAINTENANCE else RunSlotKind.INTERVAL)
        val intervalLabel =
            if (plan.intervalStyle == IntervalStyle.WALK_RUN) R.string.stage_kind_walk_run_interval else R.string.stage_kind_interval
        IntervalSwitchRow(
            label = stringResource(intervalLabel),
            checked = intervalSelected,
            enabled = resolve(plan, toggledSelection).getOrNull() != null,
            onToggle = { onSelectionChange(toggledSelection) },
        )
    }
    if (maxStage) MaxStageContent(onReassess)
    InsetRow(
        label = stringResource(R.string.stage_selection_stage_label),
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
        background = colors.field,
    ) {
        if (selection.kind != RunSlotKind.CHALLENGE) {
            StagePicker(plan, selection, onSelectionChange)
        } else {
            target?.let { LockedStage(it.challengeStageNumber ?: it.selectedStageNumber) }
        }
    }
    if (target == null) {
        Text(
            stringResource(R.string.stage_selection_invalid),
            color = colors.textSecondary,
            style = LearnRunTheme.typography.bodySmall,
            modifier = Modifier.testTag("stage_selection_invalid"),
        )
    } else {
        val targetLabel =
            if (target.kind == RunSlotKind.CHALLENGE) {
                R.string.stage_selection_challenge_target
            } else {
                R.string.stage_selection_maintenance_target
            }
        val time = LocalTimeFormatter.current
        InsetRow(
            label = stringResource(targetLabel, target.challengeStageNumber ?: target.selectedStageNumber),
            labelModifier = Modifier.testTag("stage_selection_target_stage"),
            hint = {
                Text(
                    stageGoalText(target.goal),
                    style = LearnRunTheme.typography.caption,
                    color = colors.textSecondary,
                    modifier = Modifier.testTag("stage_selection_goal"),
                )
            },
            background = colors.surfaceTint,
        ) {
            val range =
                stringResource(
                    R.string.stage_selection_pace_range,
                    time.pace(target.paceRange.fastSecPerKm),
                    time.pace(target.paceRange.slowSecPerKm),
                )
            val unit = stringResource(R.string.stage_selection_pace_unit)
            Text(
                buildAnnotatedString {
                    append(range)
                    withStyle(LearnRunTheme.typography.caption.toSpanStyle()) { append(unit) }
                },
                style = LearnRunTheme.typography.numberMedium,
                color = colors.primaryText,
                modifier = Modifier.testTag("stage_selection_pace"),
            )
        }
    }
}

/** 시안의 안쪽 줄: 왼쪽에 라벨·설명, 오른쪽에 값. */
@Composable
private fun InsetRow(
    label: String,
    hint: (@Composable () -> Unit)?,
    background: Color,
    labelModifier: Modifier = Modifier,
    value: @Composable () -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(LearnRunTheme.shapes.inset)
                .background(background)
                .padding(horizontal = spacing.section, vertical = spacing.md),
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
            Text(label, style = LearnRunTheme.typography.labelSmall, color = LearnRunTheme.colors.textStrong, modifier = labelModifier)
            hint?.invoke()
        }
        value()
    }
}

@Composable
private fun IntervalSwitchRow(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(LearnRunTheme.shapes.inset)
                .background(LearnRunTheme.colors.field)
                .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = { onToggle() })
                .padding(horizontal = spacing.section, vertical = spacing.xs)
                .testTag("stage_selection_interval"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = LearnRunTheme.typography.label,
            color = if (enabled) LearnRunTheme.colors.textPrimary else LearnRunTheme.colors.textDisabled,
            modifier = Modifier.weight(1f),
        )
        LearnRunSwitch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun LockedStage(number: Int) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(DesignR.drawable.ic_lucide_lock),
            contentDescription = null,
            tint = LearnRunTheme.colors.textDisabled,
            modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
        )
        Text(
            stringResource(R.string.stage_selection_stage_option, number),
            style = LearnRunTheme.typography.numberMedium,
            color = LearnRunTheme.colors.textPrimary,
        )
    }
}

@Composable
private fun StagePicker(
    plan: TodayRunPlan,
    selection: RunSelection,
    onSelectionChange: (RunSelection) -> Unit,
) {
    val colors = LearnRunTheme.colors
    val resolve = ResolveRunSelection()
    val current = plan.currentStageNumber
    val choices =
        remember(plan, selection.kind) {
            (plan.lowerStageTargets.keys + listOfNotNull(current)).sorted().mapNotNull { number ->
                val stage = if (number == current) StageSelection.Current else StageSelection.Lower(number)
                val choice = RunSelection(selection.kind, stage)
                resolve(plan, choice).getOrNull()?.let { number to choice }
            }
        }
    val selectedStage = resolve(plan, selection).getOrNull()?.selectedStageNumber
    val enabled = choices.size > 1
    // 달리기 선택은 호출자가 소유하고, 팝업의 열림 상태만 패널 안에서 관리한다.
    var expanded by remember(plan.ladderId, choices, selection) { mutableStateOf(false) }
    Box {
        Row(
            modifier =
                Modifier
                    .heightIn(min = LearnRunTheme.sizes.touchTarget)
                    .clip(LearnRunTheme.shapes.segmentOption)
                    .clickable(enabled = enabled, role = Role.Button) { expanded = true }
                    .padding(horizontal = LearnRunTheme.spacing.xs)
                    .testTag("stage_selection_picker"),
            horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (selectedStage == null) {
                    stringResource(R.string.stage_selection_choose_stage)
                } else {
                    stringResource(R.string.stage_selection_stage_option, selectedStage)
                },
                style = LearnRunTheme.typography.numberMedium,
                color = colors.textPrimary,
            )
            if (enabled) {
                Icon(
                    painter = painterResource(DesignR.drawable.ic_lucide_chevron_down),
                    contentDescription = null,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            // 긴 사다리도 화면을 채우지 않고 다섯 선택지 높이 안에서 스크롤한다.
            modifier = Modifier.heightIn(max = LearnRunTheme.sizes.touchTarget * 5),
            shape = LearnRunTheme.shapes.inset,
            containerColor = colors.surface,
        ) {
            choices.forEach { (number, choice) ->
                val isSelected = number == selectedStage
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(
                                if (number == current) R.string.stage_selection_current_option else R.string.stage_selection_stage_option,
                                number,
                            ),
                            color = if (isSelected) colors.primaryText else colors.textSecondary,
                            style = LearnRunTheme.typography.label,
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelectionChange(choice)
                    },
                    modifier =
                        Modifier
                            .heightIn(min = LearnRunTheme.sizes.touchTarget)
                            .testTag("stage_selection_option_$number")
                            .semantics { selected = isSelected },
                )
            }
        }
    }
}

@Composable
private fun MaxStageContent(onReassess: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
        Text(
            stringResource(R.string.stage_max_reached),
            style = LearnRunTheme.typography.bodySmall,
            color = LearnRunTheme.colors.textSecondary,
        )
        LearnRunKeycapButton(
            text = stringResource(R.string.stage_selection_reassess),
            onClick = onReassess,
            style = LearnRunKeycapStyle.SECONDARY,
            modifier = Modifier.testTag("stage_selection_reassess"),
        )
    }
}
