package com.learnrun.feature.engagement.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.engagement.StreakSummary
import com.learnrun.feature.engagement.R
import com.learnrun.feature.engagement.weekProgress
import java.time.LocalDate

object WeeklyGoalCardTestTags {
    const val CARD = "engagement_weekly_goal_card"
    const val DISMISS = "engagement_weekly_goal_card_dismiss"
}

/**
 * 홈 이번 주 목표 달성 카드(012 FR-025, 시안 194:2, research R17). [StreakSummary.goalCardPending]일 때만 그린다.
 * 연속 기록은 목표를 채운 순간 늘어난 값이다(FR-007). 알림이 켜져 있으면 이번 주 알림을 쉰다는 안내를 붙인다(FR-015).
 * 처음 그릴 때 [onShown]을 한 번 불러 같은 주에 다시 띄우지 않게 한다. 닫기는 화면에서만 숨긴다.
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

    LearnRunCard(modifier = modifier.testTag(WeeklyGoalCardTestTags.CARD)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = weekProgress(summary),
                style = LearnRunTheme.typography.label,
                color = LearnRunTheme.colors.cautionText,
            )
            Box {
                IconButton(onClick = onDismiss, modifier = Modifier.testTag(WeeklyGoalCardTestTags.DISMISS)) {
                    Icon(
                        painter = painterResource(R.drawable.ic_engagement_close),
                        contentDescription = stringResource(R.string.engagement_goal_card_dismiss),
                        tint = LearnRunTheme.colors.textStrong,
                        modifier = Modifier.size(LearnRunTheme.sizes.icon),
                    )
                }
            }
        }
        Text(
            text = stringResource(R.string.engagement_goal_card_title),
            style = LearnRunTheme.typography.headline,
            color = LearnRunTheme.colors.textPrimary,
        )
        Text(
            text = stringResource(R.string.engagement_goal_card_streak, summary.currentStreak),
            style = LearnRunTheme.typography.body,
            color = LearnRunTheme.colors.textSecondary,
        )
        if (reminderEnabled) {
            Text(
                text = stringResource(R.string.engagement_goal_card_reminder_rest),
                style = LearnRunTheme.typography.body,
                color = LearnRunTheme.colors.textSecondary,
            )
        }
    }
}
