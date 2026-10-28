package com.learnrun.feature.engagement.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunSmallRoundIconButton
import com.learnrun.core.designsystem.component.LearnRunStatusPill
import com.learnrun.core.designsystem.component.LearnRunStatusPillTone
import com.learnrun.core.designsystem.component.diorama.WeekFlags
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.engagement.StreakSummary
import com.learnrun.feature.engagement.R
import com.learnrun.feature.engagement.weekProgress
import java.time.LocalDate
import com.learnrun.core.designsystem.R as DesignR

object WeeklyGoalCardTestTags {
    const val CARD = "engagement_weekly_goal_card"
    const val DISMISS = "engagement_weekly_goal_card_dismiss"
}

/**
 * 홈 이번 주 목표 달성 카드(012 FR-025, 시안 194:2, research R17). [StreakSummary.goalCardPending]일 때만 그린다.
 * 연속 기록은 목표를 채운 순간 늘어난 값이다(FR-007). 알림이 켜져 있으면 이번 주 알림을 쉰다는 안내를 붙인다(FR-015).
 * 처음 그릴 때 [onShown]을 한 번 불러 같은 주에 다시 띄우지 않게 한다. 닫기는 화면에서만 숨긴다.
 * 모양은 004 홈 안내 카드(이번 주 목표 달성)와 같다: 상태 알약·닫기, 제목·설명, 이번 주 깃발.
 */
@Composable
fun WeeklyGoalCard(
    summary: StreakSummary,
    reminderEnabled: Boolean,
    onShown: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!summary.goalCardPending) return
    val shown by rememberUpdatedState(onShown)
    LaunchedEffect(summary.thisWeekStart) { shown(summary.thisWeekStart) }

    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val frequency = summary.thisWeekFrequency
    LearnRunCard(
        modifier = modifier.fillMaxWidth().testTag(WeeklyGoalCardTestTags.CARD),
        contentPadding = PaddingValues(start = spacing.lg, end = spacing.lg, top = spacing.md, bottom = spacing.section),
    ) {
        Box(Modifier.fillMaxWidth()) {
            LearnRunStatusPill(
                text = stringResource(R.string.engagement_goal_card_cap, summary.thisWeekCompleted, frequency?.toString() ?: "-"),
                tone = LearnRunStatusPillTone.ORANGE,
            )
            LearnRunSmallRoundIconButton(
                icon = DesignR.drawable.ic_lucide_x,
                contentDescription = stringResource(R.string.engagement_goal_card_dismiss),
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.TopEnd).testTag(WeeklyGoalCardTestTags.DISMISS),
            )
        }
        Text(
            text = stringResource(R.string.engagement_goal_card_title),
            style = LearnRunTheme.typography.headline,
            color = colors.textPrimary,
            modifier = Modifier.padding(top = spacing.xs).semantics { heading() },
        )
        Column(Modifier.padding(top = spacing.xs)) {
            Text(
                text = stringResource(R.string.engagement_goal_card_streak, summary.currentStreak),
                style = LearnRunTheme.typography.bodySmall,
                color = colors.textStrong,
            )
            if (reminderEnabled) {
                Text(
                    text = stringResource(R.string.engagement_goal_card_reminder_rest),
                    style = LearnRunTheme.typography.bodySmall,
                    color = colors.textStrong,
                )
            }
        }
        val total = frequency ?: summary.thisWeekCompleted
        val done = minOf(summary.thisWeekCompleted, total)
        Row(
            modifier = Modifier.padding(top = spacing.md),
            horizontalArrangement = Arrangement.spacedBy(spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WeekFlags(total = total, done = done)
            Column(verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
                Text(text = weekProgress(summary), style = LearnRunTheme.typography.numberSmall, color = colors.textPrimary)
                Text(
                    text = stringResource(R.string.engagement_goal_card_flags, done),
                    style = LearnRunTheme.typography.caption,
                    color = colors.textSecondary,
                )
            }
        }
    }
}
