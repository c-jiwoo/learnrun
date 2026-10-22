package com.learnrun.feature.stage.selection

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.learnrun.core.designsystem.component.LearnRunToggle
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunShapes
import com.learnrun.core.designsystem.theme.LearnRunSpacing
import com.learnrun.core.designsystem.theme.WhiteGlassStyle
import com.learnrun.core.designsystem.theme.WhiteGlassTheme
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
import com.learnrun.feature.stage.stageGoalAnnotatedText

@Composable
fun RunSelectionPanel(
    plan: TodayRunPlan,
    selection: RunSelection,
    onSelectionChange: (RunSelection) -> Unit,
    onReassess: () -> Unit,
    modifier: Modifier = Modifier,
) {
    WhiteGlassTheme {
        Card(
            modifier = modifier.fillMaxWidth(),
            shape = LearnRunShapes.largeCardShape,
            colors = CardDefaults.cardColors(containerColor = WhiteGlassStyle.glassFallback),
            border = BorderStroke(LearnRunSpacing.glassBorder, WhiteGlassStyle.glassBorder),
        ) {
            Column(
                Modifier.padding(LearnRunSpacing.cardPadding),
                verticalArrangement = Arrangement.spacedBy(LearnRunSpacing.section),
            ) {
                Text(
                    stringResource(R.string.stage_selection_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { heading() },
                )
                if (plan.readiness != StageReadiness.READY) {
                    Text(
                        stringResource(R.string.stage_selection_locked),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.testTag("stage_selection_locked"),
                    )
                } else {
                    ReadySelectionContent(plan, selection, onSelectionChange, onReassess)
                }
            }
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
    val resolve = ResolveRunSelection()
    val target = resolve(plan, selection).getOrNull()
    val maintenance = RunSelection(RunSlotKind.MAINTENANCE)
    val challenge = RunSelection(RunSlotKind.CHALLENGE)
    plan.currentStageNumber?.let { current ->
        Text(
            stringResource(R.string.stage_current_stage, current),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag("stage_selection_current_stage"),
        )
    }
    Column(Modifier.selectableGroup()) {
        KindOption(
            kind = RunSlotKind.MAINTENANCE,
            selected = target?.kind == RunSlotKind.MAINTENANCE || target?.kind == RunSlotKind.INTERVAL,
            enabled = resolve(plan, maintenance).getOrNull() != null,
            onClick = { onSelectionChange(maintenance) },
            modifier = Modifier.testTag("stage_selection_maintenance"),
        )
        if (plan.challenge == ChallengeAvailability.MaxStageReached) {
            MaxStageContent(onReassess)
        } else {
            KindOption(
                kind = RunSlotKind.CHALLENGE,
                selected = target?.kind == RunSlotKind.CHALLENGE,
                enabled = resolve(plan, challenge).getOrNull() != null,
                onClick = { onSelectionChange(challenge) },
                modifier = Modifier.testTag("stage_selection_challenge"),
            )
        }
    }
    if (selection.kind != RunSlotKind.CHALLENGE) {
        val intervalSelected = selection.kind == RunSlotKind.INTERVAL
        val toggledSelection = selection.copy(kind = if (intervalSelected) RunSlotKind.MAINTENANCE else RunSlotKind.INTERVAL)
        val intervalLabel =
            if (plan.intervalStyle == IntervalStyle.WALK_RUN) R.string.stage_kind_walk_run_interval else R.string.stage_kind_interval
        LearnRunToggle(
            label = stringResource(intervalLabel),
            checked = intervalSelected,
            onCheckedChange = { onSelectionChange(toggledSelection) },
            enabled = resolve(plan, toggledSelection).getOrNull() != null,
            modifier = Modifier.testTag("stage_selection_interval"),
        )
        StagePicker(plan, selection, onSelectionChange)
    }
    if (target == null) {
        Text(
            stringResource(R.string.stage_selection_invalid),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag("stage_selection_invalid"),
        )
    } else {
        val targetLabel =
            if (target.kind == RunSlotKind.CHALLENGE) {
                R.string.stage_selection_challenge_target
            } else {
                R.string.stage_selection_maintenance_target
            }
        Text(
            stringResource(
                targetLabel,
                target.challengeStageNumber ?: target.selectedStageNumber,
            ),
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.testTag("stage_selection_target_stage"),
        )
        Text(
            stageGoalAnnotatedText(target.goal),
            style = MaterialTheme.typography.bodyLarge.copy(lineHeight = WhiteGlassStyle.targetNumber.lineHeight),
            modifier = Modifier.testTag("stage_selection_goal"),
        )
        val time = LocalTimeFormatter.current
        Text(
            stringResource(
                R.string.stage_selection_pace,
                time.pace(target.paceRange.fastSecPerKm),
                time.pace(target.paceRange.slowSecPerKm),
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("stage_selection_pace"),
        )
    }
}

@Composable
private fun StagePicker(
    plan: TodayRunPlan,
    selection: RunSelection,
    onSelectionChange: (RunSelection) -> Unit,
) {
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
    // 달리기 선택은 호출자가 소유하고, 팝업의 열림 상태만 패널 안에서 관리한다.
    var expanded by remember(plan.ladderId, choices, selection) { mutableStateOf(false) }
    Box {
        OutlinedButton(
            onClick = { expanded = true },
            enabled = choices.size > 1,
            shape = LearnRunShapes.pillShape,
            modifier =
                Modifier.fillMaxWidth().heightIn(min = LearnRunSpacing.primaryButtonHeight).testTag("stage_selection_picker"),
        ) {
            Text(
                if (selectedStage == null) {
                    stringResource(R.string.stage_selection_choose_stage)
                } else {
                    stringResource(R.string.stage_selection_picker_value, selectedStage)
                },
                style = MaterialTheme.typography.labelLarge,
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            // 긴 사다리도 화면을 채우지 않고 다섯 선택지 높이 안에서 스크롤한다.
            modifier = Modifier.heightIn(max = LearnRunSpacing.primaryButtonHeight * 5),
            shape = LearnRunShapes.smallCardShape,
            containerColor = WhiteGlassStyle.glassFallback,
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
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelectionChange(choice)
                    },
                    modifier =
                        Modifier
                            .heightIn(min = LearnRunSpacing.primaryButtonHeight)
                            .testTag("stage_selection_option_$number")
                            .semantics { selected = isSelected },
                )
            }
        }
    }
}

@Composable
private fun KindOption(
    kind: RunSlotKind,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = LearnRunSpacing.primaryButtonHeight)
                .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(LearnRunSpacing.element),
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Text(
            runKindText(kind),
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

@Composable
private fun MaxStageContent(onReassess: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(LearnRunSpacing.element)) {
        Text(stringResource(R.string.stage_max_reached), style = MaterialTheme.typography.bodyMedium)
        Button(
            onClick = onReassess,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = LearnRunSpacing.primaryButtonHeight)
                    .testTag("stage_selection_reassess")
                    .clip(LearnRunShapes.pillShape)
                    .drawWithCache {
                        val background = WhiteGlassStyle.primary(size)
                        onDrawBehind { drawRect(background) }
                    },
            shape = LearnRunShapes.pillShape,
            colors = ButtonDefaults.buttonColors(containerColor = WhiteGlassStyle.transparent),
        ) {
            Text(stringResource(R.string.stage_selection_reassess), style = MaterialTheme.typography.labelLarge)
        }
    }
}
