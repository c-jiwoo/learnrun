package com.learnrun.feature.interval.plan

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.interval.IntervalPlan
import com.learnrun.core.domain.interval.IntervalSegmentPlan
import com.learnrun.core.domain.interval.SegmentKind
import com.learnrun.core.domain.model.run.IntervalVariant
import com.learnrun.feature.interval.R
import com.learnrun.feature.interval.durationText

object IntervalPlanSectionTestTags {
    const val SECTION = "interval_plan_section"
}

// 구간 색 견본의 윗면. 아랫단은 구간 색 그대로 두고 윗면은 흰 바탕에 옅게 섞는다.
private const val SWATCH_FACE_ALPHA = 0.4f

/**
 * 005 시작 화면 인터벌 구역 slot에 들어가는 구성 표시(FR-001~005, contracts/interval-plan.md).
 * 시안 219:2처럼 005 "오늘의 달리기" 카드 안 선택 아래에 들어가므로 카드 틀 없이 그린다.
 * plan은 005 ViewModel이 `IntervalPlanner.build`로 만들어 넘긴다. 시작은 005의 단일 시작 버튼이라 이 구역에는 버튼이 없다.
 */
@Composable
fun IntervalPlanSection(
    plan: IntervalPlan,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val typography = LearnRunTheme.typography
    val spacing = LearnRunTheme.spacing
    val walkRun = plan.variant == IntervalVariant.WALK_RUN
    val fast = plan.segments.first { it.kind == SegmentKind.FAST }
    val recovery = plan.segments.first { it.kind == SegmentKind.RECOVERY }
    val fastSegment = stringResource(if (walkRun) R.string.interval_plan_run_segment else R.string.interval_plan_fast_segment)
    val recoverySegment = stringResource(R.string.interval_plan_recovery_segment)
    Column(modifier = modifier.fillMaxWidth().testTag(IntervalPlanSectionTestTags.SECTION)) {
        // SC-002: 오늘 몇 번 빠르게 달리는지 첫 줄에 둔다. 오른쪽에는 전체 시간을 둔다.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text =
                    stringResource(
                        if (walkRun) R.string.interval_plan_headline_walk_run else R.string.interval_plan_headline,
                        plan.repetitions,
                    ),
                color = colors.textPrimary,
                style = typography.label,
                modifier = Modifier.weight(1f),
            )
            Text(durationText(plan.totalPlannedMs), color = colors.textSecondary, style = typography.caption)
        }
        Column {
            SegmentRow(colors.intervalWarmup) {
                SegmentName(stringResource(R.string.interval_plan_warmup))
                SegmentDuration(durationText(plan.plannedMsOf(SegmentKind.WARMUP)))
            }
            SegmentRow(colors.intervalFast) {
                Text(
                    text =
                        stringResource(
                            R.string.interval_plan_repeat,
                            plan.fastLabel,
                            durationText(fast.plannedMs),
                            if (walkRun) plan.recoveryLabel else stringResource(R.string.interval_plan_repeat_slow),
                            durationText(recovery.plannedMs),
                            plan.repetitions,
                        ),
                    color = colors.textPrimary,
                    style = typography.label,
                    modifier = Modifier.weight(1f),
                )
            }
            SegmentRow(colors.intervalWarmup) {
                SegmentName(stringResource(R.string.interval_plan_cooldown))
                SegmentDuration(durationText(plan.plannedMsOf(SegmentKind.COOLDOWN)))
            }
        }
        Column(
            modifier =
                Modifier
                    .padding(top = spacing.md)
                    .fillMaxWidth()
                    .clip(LearnRunTheme.shapes.inset)
                    .background(colors.surfaceTint)
                    .padding(horizontal = spacing.md, vertical = spacing.sm),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            fast.targetPace?.let { pace ->
                val time = LocalTimeFormatter.current
                PlanRow(
                    stringResource(R.string.interval_plan_target_pace, fastSegment),
                    stringResource(R.string.interval_plan_pace_range, time.pace(pace.fastSecPerKm), time.pace(pace.slowSecPerKm)),
                    colors.accentText,
                )
            }
            PlanRow(recoverySegment, plan.recoveryLabel, colors.successText)
            plan.heartRateBasis?.let { basis ->
                HeartRateRow(fastSegment, fast, basis.estimated)
                HeartRateRow(recoverySegment, recovery, basis.estimated)
                if (basis.estimated) {
                    Text(
                        text = stringResource(R.string.interval_plan_heart_rate_basis_estimated, basis.maxHeartRate),
                        color = colors.textSecondary,
                        style = typography.caption,
                    )
                }
            }
        }
    }
}

@Composable
private fun SegmentName(text: String) {
    Text(text, color = LearnRunTheme.colors.textPrimary, style = LearnRunTheme.typography.label)
}

@Composable
private fun RowScope.SegmentDuration(text: String) {
    Text(
        text,
        color = LearnRunTheme.colors.textStrong,
        style = LearnRunTheme.typography.bodySmall,
        modifier = Modifier.weight(1f),
    )
}

/** 구간 색 견본을 앞에 둔 한 줄. 시안처럼 줄마다 아래에 옅은 구분선을 긋는다. */
@Composable
private fun SegmentRow(
    swatch: Color,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(LearnRunTheme.sizes.intervalSwatch)
                .clip(LearnRunTheme.shapes.swatch)
                .background(swatch)
                .padding(bottom = spacing.xxs)
                .clip(LearnRunTheme.shapes.swatch)
                .background(swatch.copy(alpha = SWATCH_FACE_ALPHA).compositeOver(colors.surface)),
        )
        content()
    }
    Box(Modifier.fillMaxWidth().height(Dp.Hairline).background(colors.line))
}

@Composable
private fun HeartRateRow(
    segmentName: String,
    segment: IntervalSegmentPlan,
    estimated: Boolean,
) {
    val min = segment.targetHeartRateMin ?: return
    val max = segment.targetHeartRateMax ?: return
    PlanRow(
        stringResource(R.string.interval_plan_target_heart_rate, segmentName),
        stringResource(if (estimated) R.string.interval_plan_heart_rate_estimated else R.string.interval_plan_heart_rate, min, max),
        LearnRunTheme.colors.textStrong,
    )
}

@Composable
private fun PlanRow(
    label: String,
    value: String,
    valueColor: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = LearnRunTheme.colors.textStrong,
            style = LearnRunTheme.typography.labelSmall,
            modifier = Modifier.weight(1f),
        )
        Text(text = value, color = valueColor, style = LearnRunTheme.typography.label)
    }
}

private fun IntervalPlan.plannedMsOf(kind: SegmentKind): Long = segments.filter { it.kind == kind }.sumOf { it.plannedMs }
