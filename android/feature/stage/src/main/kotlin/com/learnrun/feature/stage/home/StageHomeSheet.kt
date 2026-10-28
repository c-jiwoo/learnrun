package com.learnrun.feature.stage.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import com.learnrun.core.designsystem.component.LearnRunIconTile
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunSheet
import com.learnrun.core.designsystem.component.LearnRunStatusPill
import com.learnrun.core.designsystem.component.LearnRunStatusPillTone
import com.learnrun.core.designsystem.component.LearnRunTag
import com.learnrun.core.designsystem.component.LearnRunTagTone
import com.learnrun.core.designsystem.component.LearnRunTextLink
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
import com.learnrun.feature.stage.stageGoalText
import com.learnrun.core.designsystem.R as DesignR

private enum class SheetKind { CURRENT, CHALLENGE, LOWER }

/**
 * 단계 시트. 누른 섬 단계의 회차 종류·목표·페이스와 그 회차의 규칙, 이번 주 몇 번째인지를 보이고 출발 버튼을 둔다.
 * 지금 단계는 기록 유지, 바로 위 단계는 기록 도전, 지난 단계는 가볍게 달리는 기록 유지다. 출발은 모두 [onStartRun]으로 간다.
 * 시트 전체 높이를 [onMeasured]로 알려 섬을 시트 위로 끌어올리게 한다. 원본 홈 4안 단계 시트다.
 */
@Composable
internal fun StageSheet(
    visible: Boolean,
    plan: TodayRunPlan,
    stage: Int,
    onClose: () -> Unit,
    onStartRun: () -> Unit,
    onOpenStage: (Int) -> Unit,
    onMeasured: (Int) -> Unit,
    scrim: (DrawScope.(Color) -> Unit)? = null,
) {
    val spacing = LearnRunTheme.spacing
    val density = LocalDensity.current
    // 시트 안 여백(손잡이 줄과 아래 여백, 내비게이션 막대)만큼을 내용 높이에 더해 시트 전체 높이를 낸다.
    val chrome =
        with(density) {
            (spacing.md + LearnRunTheme.sizes.sheetHandleHeight + spacing.section + spacing.xxl).roundToPx() +
                WindowInsets.navigationBars.getBottom(this)
        }
    LearnRunSheet(visible = visible, onDismissRequest = onClose, modifier = Modifier.testTag("stage_sheet"), scrim = scrim) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .onSizeChanged { onMeasured(it.height + chrome) },
        ) {
            SheetContent(plan, stage, onClose, onStartRun, onOpenStage)
        }
    }
}

@Composable
private fun ColumnScope.SheetContent(
    plan: TodayRunPlan,
    stage: Int,
    onClose: () -> Unit,
    onStartRun: () -> Unit,
    onOpenStage: (Int) -> Unit,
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
    val recommended = if (kind == SheetKind.CHALLENGE) challengeNext else kind == SheetKind.CURRENT && !challengeNext
    val goal = plan.goalFor(stage)
    val pace = plan.paceFor(stage)
    val zoneName = LearnRunTheme.zones.forStage(stage).name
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
        Text(
            stringResource(
                if (kind == SheetKind.CURRENT) R.string.stage_home_sheet_label_current else R.string.stage_home_sheet_label,
                stage,
                zoneName,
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
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
                Text(
                    numberText(stageGoalText(goal)),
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
                Text(
                    stringResource(R.string.stage_home_sheet_pace_note),
                    color = colors.textSecondary,
                    style = LearnRunTheme.typography.caption,
                )
            }
        }
        ZoneEmblem(zone = zoneOf(stage), size = LearnRunTheme.sizes.controlButton)
    }

    Text(
        text =
            when (kind) {
                SheetKind.CURRENT -> {
                    if (plan.maxReached()) {
                        stringResource(
                            R.string.stage_max_reached,
                        )
                    } else {
                        stringResource(R.string.stage_home_sheet_current_desc)
                    }
                }

                SheetKind.CHALLENGE -> {
                    stringResource(R.string.stage_home_sheet_next_desc, current, stage)
                }

                SheetKind.LOWER -> {
                    stringResource(R.string.stage_home_sheet_lower_desc, current)
                }
            },
        color = colors.textPrimary,
        style = LearnRunTheme.typography.body,
        modifier = Modifier.padding(top = spacing.sm),
    )

    when (kind) {
        SheetKind.CURRENT -> if (challengeNext) RecommendLink(slot, current + 1) { onOpenStage(current + 1) }
        SheetKind.CHALLENGE -> ChallengeRules(goal = stageGoalText(goal))
        SheetKind.LOWER -> PassedNote(stage + 1)
    }

    val xp = if (kind == SheetKind.CHALLENGE) HomeDemo.CHALLENGE_XP else HomeDemo.MAINTENANCE_XP
    val completed = requireNotNull(plan.completedRuns)
    val frequency = requireNotNull(plan.weeklyFrequency)
    val progressDescription = stringResource(R.string.stage_weekly_progress_description, completed, frequency)
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = spacing.md),
        horizontalArrangement = Arrangement.spacedBy(spacing.sm, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            buildAnnotatedString {
                withStyle(
                    LearnRunTheme.typography.numberSmall
                        .toSpanStyle()
                        .copy(color = colors.textPrimary),
                ) { append(xp) }
                append(" ")
                append(stringResource(if (kind == SheetKind.CHALLENGE) R.string.stage_home_sheet_xp else R.string.stage_home_sheet_xp_done))
            },
            color = colors.textSecondary,
            style = LearnRunTheme.typography.caption,
        )
        Dot()
        Text(
            stringResource(R.string.stage_home_sheet_slot, slot),
            color = colors.textSecondary,
            style = LearnRunTheme.typography.caption,
            modifier = Modifier.testTag("stage_weekly_progress").semantics { contentDescription = progressDescription },
        )
        Dot()
        Text(
            stringResource(R.string.stage_home_sheet_pass_percent, HomeDemo.PASS_PERCENT),
            color = colors.textSecondary,
            style = LearnRunTheme.typography.caption,
        )
    }

    LearnRunKeycapButton(
        text =
            when (kind) {
                SheetKind.CURRENT -> stringResource(R.string.stage_home_sheet_start_current)
                SheetKind.CHALLENGE -> stringResource(R.string.stage_home_sheet_start_challenge)
                SheetKind.LOWER -> stringResource(R.string.stage_home_sheet_start_lower, stage)
            },
        onClick = onStartRun,
        modifier = Modifier.padding(top = spacing.section).testTag("stage_start_run"),
    )
    Row(Modifier.fillMaxWidth().padding(top = spacing.xxs), horizontalArrangement = Arrangement.Center) {
        if (kind == SheetKind.CHALLENGE) LearnRunTextLink(stringResource(R.string.stage_home_sheet_interval), onClick = onStartRun)
        LearnRunTextLink(stringResource(R.string.stage_home_sheet_close), onClick = onClose, color = colors.textSecondary)
    }
}

@Composable
private fun Dot() {
    Text(
        stringResource(R.string.stage_home_sheet_separator),
        color = LearnRunTheme.colors.textSecondary,
        style = LearnRunTheme.typography.caption,
        modifier = Modifier.clearAndSetSemantics {},
    )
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
        RuleRow(DesignR.drawable.ic_lucide_timer, stringResource(R.string.stage_home_sheet_done_label)) {
            stringResource(R.string.stage_home_sheet_done_rule, goal + if (hasFinalConsonant(goal)) "을" else "를")
        }
        RuleRow(DesignR.drawable.ic_lucide_target, stringResource(R.string.stage_home_sheet_pass_label)) {
            stringResource(R.string.stage_home_sheet_pass_rule, HomeDemo.PASS_PERCENT)
        }
        Text(stringResource(R.string.stage_home_sheet_rule_note), color = colors.textSecondary, style = LearnRunTheme.typography.caption)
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
