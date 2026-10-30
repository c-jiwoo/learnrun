package com.learnrun.feature.prerun.section

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.prerun.model.PreRunScreenMode
import com.learnrun.core.domain.prerun.model.PreRunState
import com.learnrun.feature.prerun.R

/**
 * 이번 주 회차와 종류·단계 선택(app이 넣는 slot, 004가 확정한 목표·목표 페이스 포함), 예약 교체 안내를 담는다.
 * 단계는 [PreRunHeader]가 맨 위에 보여 준다. 인터벌을 고르면 007 구성([intervalSection])도 시안 219:2처럼 이 카드 안 선택 아래에 둔다.
 */
@Composable
fun TodayRunCard(
    state: PreRunState,
    modifier: Modifier = Modifier,
    intervalSection: (@Composable () -> Unit)? = null,
    selectionPanel: @Composable () -> Unit,
) {
    val formatter = LocalTimeFormatter.current
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    LearnRunCard(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        Text(
            stringResource(R.string.prerun_section_today_run),
            style = LearnRunTheme.typography.title,
            color = colors.textPrimary,
            modifier = Modifier.semantics { heading() },
        )
        WeekOrdinal(state)
        selectionPanel()
        intervalSection?.invoke()
        state.todayPlan?.pendingReplacement?.let {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(LearnRunTheme.shapes.inset)
                    .background(colors.surfaceTint)
                    .padding(horizontal = spacing.section, vertical = spacing.md),
                verticalArrangement = Arrangement.spacedBy(spacing.xxs),
            ) {
                Text(
                    "다음 러닝부터 스테이지 ${it.newLadderStartStage} 목표로 바뀌어요",
                    style = LearnRunTheme.typography.label,
                    color = colors.primaryText,
                )
                goalText(it.firstGoal, formatter)?.let { goal ->
                    Text("새 목표 $goal", style = LearnRunTheme.typography.bodySmall, color = colors.textStrong)
                }
                Text(
                    "새 목표 페이스 ${formatter.pace(it.firstPaceRange.fastSecPerKm)} ~ ${formatter.pace(it.firstPaceRange.slowSecPerKm)}",
                    style = LearnRunTheme.typography.caption,
                    color = colors.textSecondary,
                )
            }
        }
    }
}

/** 이번 주 몇 번째 달리기인지(spec FR-001). 목표와 목표 페이스는 아래 단계 선택이 보여 준다. 스테이지 목표가 없으면 그리지 않는다. */
@Composable
private fun WeekOrdinal(state: PreRunState) {
    val week = state.weekOrdinal?.takeIf { state.screenMode == PreRunScreenMode.STAGE && state.resolvedTarget != null } ?: return
    Text(
        stringResource(R.string.start_week_ordinal, week),
        style = LearnRunTheme.typography.labelSmall,
        color = LearnRunTheme.colors.textSecondary,
    )
}
