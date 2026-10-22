package com.learnrun.feature.prerun.section

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.format.TimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.prerun.model.PreRunState
import java.math.BigDecimal

/** 004가 확정한 목표를 표시하고 종류·단계 선택은 app이 제공한 slot에 맡긴다. */
@Composable
fun TodayRunCard(
    state: PreRunState,
    modifier: Modifier = Modifier,
    selectionPanel: @Composable () -> Unit,
) {
    val target = state.resolvedTarget
    val formatter = LocalTimeFormatter.current
    LearnRunCard(modifier) {
        Text("오늘의 달리기", style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary)
        state.weekOrdinal?.let {
            Text(
                "이번 주 ${it}번째",
                style = LearnRunTheme.typography.caption,
                color = LearnRunTheme.colors.textSecondary,
            )
        }
        target?.let {
            val goal = goalText(it.goal, formatter) ?: return@let
            Text(goal, style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary)
            Text(
                "목표 페이스 ${formatter.pace(it.paceRange.fastSecPerKm)} ~ ${formatter.pace(it.paceRange.slowSecPerKm)}",
                style = LearnRunTheme.typography.body,
                color = LearnRunTheme.colors.primaryText,
            )
        }
        state.todayPlan?.pendingReplacement?.let {
            Text(
                "다음 달리기부터 ${it.newLadderStartStage}단계 목표로 바뀌어요",
                style = LearnRunTheme.typography.bodySmall,
                color = LearnRunTheme.colors.textSecondary,
            )
            goalText(it.firstGoal, formatter)?.let { goal ->
                Text("새 목표 $goal", style = LearnRunTheme.typography.body, color = LearnRunTheme.colors.textPrimary)
            }
            Text(
                "새 목표 페이스 ${formatter.pace(it.firstPaceRange.fastSecPerKm)} ~ ${formatter.pace(it.firstPaceRange.slowSecPerKm)}",
                style = LearnRunTheme.typography.bodySmall,
                color = LearnRunTheme.colors.primaryText,
            )
        }
        selectionPanel()
    }
}

private fun goalText(
    goal: Goal,
    formatter: TimeFormatter,
): String? =
    when (goal.axis) {
        Axis.DURATION -> "${formatter.elapsed(requireNotNull(goal.durationMs))} 이어 달리기"
        Axis.DISTANCE -> "${kilometers(requireNotNull(goal.distanceMeters))}km 달리기"
        Axis.RECORD -> "${kilometers(requireNotNull(goal.distanceMeters))}km · 목표 ${formatter.elapsed(requireNotNull(goal.targetTimeMs))}"
        Axis.WEIGHT -> null
    }

private fun kilometers(meters: Double): String =
    BigDecimal
        .valueOf(meters)
        .movePointLeft(3)
        .stripTrailingZeros()
        .toPlainString()
