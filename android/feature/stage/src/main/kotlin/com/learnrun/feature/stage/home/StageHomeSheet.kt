package com.learnrun.feature.stage.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import com.learnrun.core.designsystem.component.LearnRunIconTile
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunSheet
import com.learnrun.core.designsystem.component.LearnRunStatusPill
import com.learnrun.core.designsystem.component.LearnRunStatusPillTone
import com.learnrun.core.designsystem.component.LearnRunTag
import com.learnrun.core.designsystem.component.LearnRunTagTone
import com.learnrun.core.designsystem.component.LearnRunTextLink
import com.learnrun.core.designsystem.component.diorama.StageNodeState
import com.learnrun.core.designsystem.component.diorama.ZoneEmblem
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.theme.IconTileColors
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.stage.model.ChallengeAvailability
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.feature.stage.R
import com.learnrun.feature.stage.runKindText
import com.learnrun.feature.stage.selection.StageGoalRows
import com.learnrun.core.designsystem.R as DesignR

private enum class SheetKind { CURRENT, CHALLENGE, LOWER }

/**
 * 단계 시트. 누른 섬 단계의 회차 종류·목표·페이스와 그 회차의 규칙, 이번 주 몇 번째인지를 보이고 출발 버튼을 둔다.
 * 지금 단계는 기록 유지, 지난 단계는 가볍게 달리는 기록 유지, 그 위 단계는 모두 그 단계 기록 도전을 보인다(FR-019).
 * 바로 위 단계가 아니어도 잠긴 단계를 골라 바로 도전할 수 있다. 기록 도전 출발은 [onStartChallenge]에 도전 단계를 넘기고,
 * 지금·지난 단계 출발은 [onStartRun]에 지난 단계 번호(지금 단계면 null)를 넘긴다. 시작 화면에서는 스테이지를 바꾸지 않는다(2026-11-06). 원본 홈 4안 단계 시트다. 잠긴 단계 기록 도전은 시안이 없어 199:2 기록 도전 시트를 따른다.
 */
@Composable
internal fun StageSheet(
    visible: Boolean,
    plan: TodayRunPlan,
    stage: Int,
    onClose: () -> Unit,
    onStartRun: (lowerStage: Int?) -> Unit,
    onStartChallenge: (Int) -> Unit,
    onOpenStage: (Int) -> Unit,
    onSetNextGoal: () -> Unit = {},
    stageContent: @Composable ((stage: Int) -> Unit)? = null,
    scrim: (DrawScope.(Color) -> Unit)? = null,
) {
    // 어느 단계를 열어도 시트 높이는 같다. 가장 긴 내용(기록 도전·잠긴 단계 기록 도전)이 스크롤 없이 들어가는 높이에 맞추고,
    // 내용은 위에서부터 채운다. 화면보다 길면 그 안에서만 스크롤한다. 버튼은 늘 시트 아래에 둔다.
    LearnRunSheet(visible = visible, onDismissRequest = onClose, modifier = Modifier.testTag("stage_sheet"), scrim = scrim) {
        val current = plan.current()
        // 계획에 목표가 없는 위 단계(최고 단계 너머 등)만 고를 수 없는 잠긴 안내로 둔다.
        val unavailable = stage > current && !plan.canChallenge(stage)
        val challenge = (current + 1).takeIf { plan.canChallenge(it) }
        val lockedSample = (current + 2).takeIf { plan.canChallenge(it) }
        SameHeightBody(
            references =
                listOfNotNull(
                    challenge?.let { { SheetContent(plan, it, onOpenStage = {}) } },
                    lockedSample?.let { { SheetContent(plan, it, onOpenStage = {}) } },
                ),
            // 가장 긴 내용 아래에 버튼 하나(높이와 버튼 위 간격)만큼 여유를 더 둔다.
            extra = LearnRunTheme.sizes.primaryButtonHeight + LearnRunTheme.spacing.md,
            modifier = Modifier.weight(1f, fill = false),
        ) {
            if (unavailable) {
                LockedStageBody(plan, stage)
            } else {
                SheetContent(plan, stage, onOpenStage, onSetNextGoal)
                // 단계마다 다른 모듈이 붙이는 내용(018 1단계 배치 요약 등). 시트 높이 기준에는 넣지 않고, 길면 이 칸 안에서 스크롤한다.
                stageContent?.invoke(stage)
            }
        }
        if (!unavailable) SheetButton(plan, stage, onStartRun, onStartChallenge)
    }
}

/**
 * [content]를 [references] 가운데 가장 긴 것보다 [extra]만큼 높은 칸에 그린다. 참고 내용은 재기만 하고 그리지 않는다.
 * [content]가 더 길거나 화면이 모자라면 칸 안에서 스크롤한다.
 */
@Composable
private fun SameHeightBody(
    references: List<@Composable ColumnScope.() -> Unit>,
    extra: Dp,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    SubcomposeLayout(modifier) { constraints ->
        val loose = Constraints(maxWidth = constraints.maxWidth)
        val tallest =
            references
                .mapIndexed { index, reference ->
                    subcompose("reference$index") { Column(Modifier.clearAndSetSemantics {}, content = reference) }
                        .maxOfOrNull { it.measure(loose).height } ?: 0
                }.maxOrNull() ?: 0
        val natural =
            subcompose("natural") { Column(Modifier.clearAndSetSemantics {}, content = content) }.maxOfOrNull { it.measure(loose).height }
                ?: 0
        val height = maxOf(tallest + extra.roundToPx(), natural).coerceAtMost(constraints.maxHeight)
        val body =
            subcompose("body") { Column(Modifier.verticalScroll(rememberScrollState()), content = content) }
                .first()
                .measure(Constraints.fixed(constraints.maxWidth, height))
        layout(constraints.maxWidth, height) { body.place(0, 0) }
    }
}

/** 시트 아래 출발 버튼. 위 단계는 그 단계 기록 도전 준비로, 지금·지난 단계는 오늘의 러닝 준비로 간다. */
@Composable
private fun SheetButton(
    plan: TodayRunPlan,
    stage: Int,
    onStartRun: (lowerStage: Int?) -> Unit,
    onStartChallenge: (Int) -> Unit,
) {
    val current = plan.current()
    LearnRunKeycapButton(
        text =
            when {
                stage > current -> stringResource(R.string.stage_home_sheet_start_challenge)
                stage == current -> stringResource(R.string.stage_home_sheet_start_current)
                else -> stringResource(R.string.stage_home_sheet_start_lower, stage)
            },
        onClick = { if (stage > current) onStartChallenge(stage) else onStartRun(stage.takeIf { it < current }) },
        modifier = Modifier.padding(top = LearnRunTheme.spacing.md).testTag("stage_start_run"),
    )
}

@Composable
private fun ColumnScope.SheetContent(
    plan: TodayRunPlan,
    stage: Int,
    onOpenStage: (Int) -> Unit,
    onSetNextGoal: () -> Unit = {},
) {
    val spacing = LearnRunTheme.spacing
    val colors = LearnRunTheme.colors
    val time = LocalTimeFormatter.current
    val current = plan.current()
    val kind =
        when {
            stage > current -> SheetKind.CHALLENGE
            stage == current -> SheetKind.CURRENT
            else -> SheetKind.LOWER
        }
    val challengeNext = nextRunKind(plan) == RunSlotKind.CHALLENGE && plan.challenge is ChallengeAvailability.Available
    // 주간 기본 배치의 도전 추천은 바로 위 단계에만 단다(FR-002). 그 위 단계는 잠김 표시와 건너뛰는 단계 안내를 단다.
    val skipped = kind == SheetKind.CHALLENGE && plan.nodeState(stage) == StageNodeState.LOCKED
    val recommended =
        if (kind == SheetKind.CHALLENGE) challengeNext && stage == current + 1 else kind == SheetKind.CURRENT && !challengeNext
    val goal = plan.goalFor(stage)
    val pace = plan.paceFor(stage)
    val slot = requireNotNull(plan.nextSlotIndex)
    val goalColor =
        when (kind) {
            SheetKind.CURRENT -> colors.primaryText
            SheetKind.CHALLENGE -> colors.accentText
            SheetKind.LOWER -> colors.textPrimary
        }

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        LearnRunStatusPill(
            text =
                when (kind) {
                    SheetKind.CURRENT -> runKindText(RunSlotKind.MAINTENANCE)
                    SheetKind.CHALLENGE -> runKindText(RunSlotKind.CHALLENGE)
                    SheetKind.LOWER -> stringResource(R.string.stage_home_sheet_lower_tag)
                },
            tone =
                when (kind) {
                    SheetKind.CURRENT -> LearnRunStatusPillTone.BLUE
                    SheetKind.CHALLENGE -> LearnRunStatusPillTone.VIOLET
                    SheetKind.LOWER -> LearnRunStatusPillTone.GRAY
                },
            modifier = Modifier.testTag("stage_next_kind").semantics(mergeDescendants = true) {},
        )
        if (recommended) LearnRunStatusPill(stringResource(R.string.stage_home_pick_today), tone = LearnRunStatusPillTone.DARK)
        if (skipped) {
            LearnRunStatusPill(
                stringResource(R.string.stage_home_locked_badge),
                tone = LearnRunStatusPillTone.GRAY,
                leadingIcon = DesignR.drawable.ic_lucide_lock,
                modifier = Modifier.testTag("stage_sheet_locked"),
            )
        }
        Text(
            stringResource(
                if (kind == SheetKind.CURRENT) R.string.stage_home_sheet_label_current else R.string.stage_home_sheet_label,
                stage,
            ),
            color = colors.textStrong,
            style = LearnRunTheme.typography.labelSmall,
        )
        if (kind == SheetKind.CURRENT && plan.judgementPendingRunIds.isNotEmpty()) {
            LearnRunTag(
                text = stringResource(R.string.stage_judgement_pending),
                tone = LearnRunTagTone.WARNING,
                modifier = Modifier.testTag("stage_judgement_pending").semantics(mergeDescendants = true) {},
            )
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth().padding(top = spacing.sm),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom,
    ) {
        Column(Modifier.weight(1f)) {
            // 목표 숫자가 길어 옆에 자리가 모자라면 "이어 달리기"를 다음 줄로 내린다. 한 줄 폭에 끼워 세로로 깨지지 않게 한다.
            // 목표 숫자 상자는 줄 높이만큼 줄여 글자가 아래로 넘치므로, 다음 줄로 내려갈 때는 간격을 둔다.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                verticalArrangement = Arrangement.spacedBy(spacing.md),
                itemVerticalAlignment = Alignment.Bottom,
            ) {
                Text(
                    numberText(plan.goalText(goal)),
                    color = goalColor,
                    style = LearnRunTheme.typography.numberBig,
                    // 시안 숫자 줄 높이(글자 크기와 같음)에 맞춰 상자를 줄이고 글자는 넘치게 그린다.
                    modifier = Modifier.testTag("stage_next_goal").numberLine(LearnRunTheme.typography.numberBig),
                )
                Text(
                    stringResource(
                        if (goal.axis ==
                            Axis.RECORD
                        ) {
                            R.string.stage_home_sheet_suffix_record
                        } else {
                            R.string.stage_home_sheet_suffix
                        },
                    ),
                    color = colors.textPrimary,
                    style = LearnRunTheme.typography.headlineSmall,
                    maxLines = 1,
                    modifier = Modifier.testTag("stage_next_goal_suffix"),
                )
            }
            Row(
                modifier = Modifier.padding(top = spacing.xxs),
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.stage_home_sheet_pace), color = colors.textSecondary, style = LearnRunTheme.typography.micro)
                Text(
                    stringResource(R.string.stage_home_pace_range, time.pace(pace.fastSecPerKm), time.pace(pace.slowSecPerKm)),
                    color = colors.primaryText,
                    style = LearnRunTheme.typography.numberSmall,
                )
            }
        }
    }

    // 바로 위 기록 도전은 아래 승급 조건이 설명을 대신한다. 더 위 단계는 몇 단계를 건너뛰는지 알린다.
    val description =
        when (kind) {
            SheetKind.CURRENT -> {
                if (plan.maxReached()) {
                    stringResource(
                        if (plan.nextGoalOnChallengeTurn()) R.string.stage_next_goal_challenge_turn else R.string.stage_max_reached,
                    )
                } else {
                    stringResource(R.string.stage_home_sheet_current_desc)
                }
            }

            SheetKind.CHALLENGE -> {
                if (skipped) stringResource(R.string.stage_home_sheet_skip_desc, current, stage - current, stage) else null
            }

            SheetKind.LOWER -> {
                stringResource(R.string.stage_home_sheet_lower_desc, current)
            }
        }
    if (description != null) {
        Text(
            text = description,
            color = colors.textPrimary,
            style = LearnRunTheme.typography.body,
            modifier = Modifier.padding(top = spacing.sm),
        )
    }

    when (kind) {
        SheetKind.CURRENT -> {
            if (challengeNext) {
                RecommendLink(slot, current + 1) { onOpenStage(current + 1) }
            } else if (plan.maxReached()) {
                LearnRunTextLink(
                    text = stringResource(R.string.stage_set_next_goal),
                    onClick = onSetNextGoal,
                    modifier = Modifier.padding(top = spacing.md).testTag("stage_sheet_next_goal"),
                )
            }
        }

        SheetKind.CHALLENGE -> {
            ChallengeRules(goal = plan.goalText(goal))
        }

        SheetKind.LOWER -> {
            PassedNote(stage + 1)
        }
    }

    // 시작 화면과 같은 이번 러닝 목표 줄(러닝 시간·목표 페이스·목표 거리). 시트 아래 빈 칸을 채운다(2026-11-11).
    StageGoalRows(goal, pace, plan.journey?.kind, Modifier.padding(top = spacing.md).testTag("stage_sheet_goal_rows"))
}

/** 옅은 회색 상자. 시트 안에서 규칙·안내를 묶는다. */
@Composable
private fun SoftPanel(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier =
            modifier
                .padding(top = LearnRunTheme.spacing.md)
                .fillMaxWidth()
                .clip(LearnRunTheme.shapes.choice)
                .background(LearnRunTheme.colors.field)
                .padding(horizontal = LearnRunTheme.spacing.lg, vertical = LearnRunTheme.spacing.md),
        verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm),
        content = content,
    )
}

/** 지금 단계 시트에서 이번 주 다음 회차로 기록 도전을 권하는 줄. 누르면 기록 도전 시트로 바꾼다. */
@Composable
private fun RecommendLink(
    slot: Int,
    target: Int,
    onClick: () -> Unit,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    Row(
        modifier =
            Modifier
                .padding(top = spacing.md)
                .fillMaxWidth()
                .clip(LearnRunTheme.shapes.choice)
                .background(colors.field)
                .clickable(role = Role.Button, onClick = onClick)
                .padding(start = spacing.lg, end = spacing.md, top = spacing.sm, bottom = spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(LearnRunTheme.sizes.iconKey).clip(LearnRunTheme.shapes.iconTile).background(colors.surface),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(DesignR.drawable.ic_lucide_flag),
                null,
                tint = colors.accentText,
                modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
            )
        }
        Text(
            buildAnnotatedString {
                append(stringResource(R.string.stage_home_sheet_recommend_prefix, slot))
                withStyle(SpanStyle(color = colors.accentText, fontWeight = FontWeight.Bold)) {
                    append(stringResource(R.string.stage_home_sheet_recommend_target, target))
                }
                append(stringResource(R.string.stage_home_sheet_recommend_suffix))
            },
            color = colors.textPrimary,
            style = LearnRunTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
        )
        Icon(
            painterResource(DesignR.drawable.ic_lucide_arrow_right),
            null,
            tint = colors.accentText,
            modifier = Modifier.size(LearnRunTheme.sizes.icon),
        )
    }
}

/** 기록 도전 승급 조건: 완료(끝까지 이어 달리기)와 통과(범위 안 시간 비율). */
@Composable
private fun ChallengeRules(goal: String) {
    val colors = LearnRunTheme.colors
    SoftPanel {
        Text(
            stringResource(R.string.stage_home_sheet_rules_title),
            color = colors.textStrong,
            style = LearnRunTheme.typography.labelSmall,
            modifier = Modifier.semantics { heading() },
        )
        RuleRow(DesignR.drawable.ic_lucide_timer, stringResource(R.string.stage_home_sheet_done_label)) {
            stringResource(R.string.stage_home_sheet_done_rule, goal + if (hasFinalConsonant(goal)) "을" else "를")
        }
        RuleRow(DesignR.drawable.ic_lucide_target, stringResource(R.string.stage_home_sheet_pass_label)) {
            stringResource(R.string.stage_home_sheet_pass_rule, HomeDemo.PASS_PERCENT)
        }
    }
}

@Composable
private fun RuleRow(
    icon: Int,
    label: String,
    rule: @Composable () -> String,
) {
    val colors = LearnRunTheme.colors
    Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md), verticalAlignment = Alignment.CenterVertically) {
        LearnRunIconTile(icon = icon, colors = sheetTileColors(), size = LearnRunTheme.sizes.iconKey, shape = LearnRunTheme.shapes.iconKey)
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(label) }
                append(rule())
            },
            color = colors.textPrimary,
            style = LearnRunTheme.typography.bodySmall,
        )
    }
}

/** 규칙·안내 줄 머리 타일. 시안은 주요 버튼과 같은 파랑→보라 면에 같은 lip이다. */
@Composable
private fun sheetTileColors() = IconTileColors(LearnRunTheme.colors.primary, LearnRunTheme.colors.primaryLip)

/** 지난 단계 시트: 언제 통과하고 올라갔는지와 낮은 단계 회차도 인정된다는 안내. */
@Composable
private fun PassedNote(promotedTo: Int) {
    val colors = LearnRunTheme.colors
    val date = HomeDemo.passedOn
    SoftPanel {
        Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md), verticalAlignment = Alignment.CenterVertically) {
            LearnRunIconTile(
                icon = DesignR.drawable.ic_lucide_check,
                colors = sheetTileColors(),
                size = LearnRunTheme.sizes.iconKey,
                shape = LearnRunTheme.shapes.iconKey,
            )
            Column {
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                            append(stringResource(R.string.stage_home_sheet_passed_on, date.monthValue, date.dayOfMonth))
                        }
                        append(stringResource(R.string.stage_home_sheet_passed, promotedTo))
                    },
                    color = colors.textPrimary,
                    style = LearnRunTheme.typography.bodySmall,
                )
                Text(
                    stringResource(R.string.stage_home_sheet_passed_note),
                    color = colors.textSecondary,
                    style = LearnRunTheme.typography.bodySmall,
                )
            }
        }
    }
}
