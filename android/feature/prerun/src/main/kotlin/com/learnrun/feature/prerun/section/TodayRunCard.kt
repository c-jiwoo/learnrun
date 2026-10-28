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
import com.learnrun.core.domain.prerun.model.PreRunState
import com.learnrun.feature.prerun.R

/**
 * 004가 확정한 목표는 [PreRunHeader]가 보여 주고, 이 카드는 종류·단계 선택(app이 넣는 slot)과 예약 교체 안내를 담는다.
 * 인터벌을 고르면 007 구성([intervalSection])도 시안 219:2처럼 이 카드 안 선택 아래에 둔다.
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
                    "다음 달리기부터 ${it.newLadderStartStage}단계 목표로 바뀌어요",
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
