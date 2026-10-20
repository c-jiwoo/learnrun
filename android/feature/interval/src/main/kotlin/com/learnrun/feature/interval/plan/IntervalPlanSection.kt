package com.learnrun.feature.interval.plan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.domain.interval.IntervalPlan
import com.learnrun.core.domain.interval.IntervalSegmentPlan
import com.learnrun.core.domain.interval.SegmentKind
import com.learnrun.core.domain.model.run.IntervalVariant
import com.learnrun.feature.interval.IntervalDimens
import com.learnrun.feature.interval.R
import com.learnrun.feature.interval.durationText

object IntervalPlanSectionTestTags {
    const val SECTION = "interval_plan_section"
}

/**
 * 005 시작 화면 인터벌 구역 slot에 들어가는 구성 표시(FR-001~005, contracts/interval-plan.md).
 * plan은 005 ViewModel이 `IntervalPlanner.build`로 만들어 넘긴다. 시작은 005의 단일 시작 버튼이라 이 구역에는 버튼이 없다.
 */
@Composable
fun IntervalPlanSection(
    plan: IntervalPlan,
    modifier: Modifier = Modifier,
) {
    val walkRun = plan.variant == IntervalVariant.WALK_RUN
    val fast = plan.segments.first { it.kind == SegmentKind.FAST }
    val recovery = plan.segments.first { it.kind == SegmentKind.RECOVERY }
    val fastSegment = stringResource(if (walkRun) R.string.interval_plan_run_segment else R.string.interval_plan_fast_segment)
    val recoverySegment = stringResource(R.string.interval_plan_recovery_segment)
    Card(
        modifier = modifier.fillMaxWidth().testTag(IntervalPlanSectionTestTags.SECTION),
        shape = RoundedCornerShape(IntervalDimens.largeCardRadius),
    ) {
        Column(
            modifier = Modifier.padding(IntervalDimens.cardPadding),
            verticalArrangement = Arrangement.spacedBy(IntervalDimens.itemGap),
        ) {
            // SC-002: 오늘 몇 번 빠르게 달리는지 첫 줄에 둔다.
            Text(
                text =
                    stringResource(
                        if (walkRun) R.string.interval_plan_headline_walk_run else R.string.interval_plan_headline,
                        plan.repetitions,
                    ),
                style = MaterialTheme.typography.titleMedium,
            )
            PlanRow(stringResource(R.string.interval_plan_warmup), durationText(plan.plannedMsOf(SegmentKind.WARMUP)))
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
                style = MaterialTheme.typography.bodyLarge,
            )
            PlanRow(stringResource(R.string.interval_plan_cooldown), durationText(plan.plannedMsOf(SegmentKind.COOLDOWN)))
            HorizontalDivider()
            fast.targetPace?.let { pace ->
                val time = LocalTimeFormatter.current
                PlanRow(
                    stringResource(R.string.interval_plan_target_pace, fastSegment),
                    stringResource(R.string.interval_plan_pace_range, time.pace(pace.fastSecPerKm), time.pace(pace.slowSecPerKm)),
                )
            }
            PlanRow(recoverySegment, plan.recoveryLabel)
            plan.heartRateBasis?.let { basis ->
                HeartRateRow(fastSegment, fast, basis.estimated)
                HeartRateRow(recoverySegment, recovery, basis.estimated)
                if (basis.estimated) {
                    Text(
                        text = stringResource(R.string.interval_plan_heart_rate_basis_estimated, basis.maxHeartRate),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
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
    )
}

@Composable
private fun PlanRow(
    label: String,
    value: String,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(IntervalDimens.itemGap)) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text = value, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun IntervalPlan.plannedMsOf(kind: SegmentKind): Long = segments.filter { it.kind == kind }.sumOf { it.plannedMs }
