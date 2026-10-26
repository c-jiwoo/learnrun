package com.learnrun.feature.engagement.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.engagement.R
import com.learnrun.feature.engagement.formatCount

object HomeEngagementBarTestTags {
    const val TOTAL_XP = "home_engagement_total_xp"
    const val CURRENT_STREAK = "home_engagement_current_streak"
}

/**
 * 004 홈 상단 보상 표시(012 FR-005·FR-011, 시안 190:2). 왼쪽에 누적 XP, 오른쪽에 "N주 연속"을 그린다. [currentStreak]가 null이면
 * (연속 기록 판정 전) 오른쪽을 비운다. 004 `StageHomeScreen`의 `topBarContent` slot에 들어가고
 * 값은 011 상단 [com.learnrun.feature.engagement.EngagementSummaryHeader]와 같다.
 */
@Composable
fun HomeEngagementBar(
    totalXp: Int,
    modifier: Modifier = Modifier,
    currentStreak: Int? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_engagement_zap),
                contentDescription = null,
                tint = LearnRunTheme.colors.warning,
                modifier = Modifier.size(LearnRunTheme.sizes.icon),
            )
            Text(
                text = formatCount(totalXp),
                style = LearnRunTheme.typography.numberMedium,
                color = LearnRunTheme.colors.textPrimary,
                modifier = Modifier.testTag(HomeEngagementBarTestTags.TOTAL_XP),
            )
            Text(
                text = stringResource(R.string.engagement_xp_unit),
                style = LearnRunTheme.typography.micro,
                color = LearnRunTheme.colors.textSecondary,
            )
        }
        if (currentStreak != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_engagement_flame),
                    contentDescription = null,
                    tint = LearnRunTheme.colors.cautionText,
                    modifier = Modifier.size(LearnRunTheme.sizes.icon),
                )
                Text(
                    text = stringResource(R.string.engagement_weeks, currentStreak),
                    style = LearnRunTheme.typography.numberMedium,
                    color = LearnRunTheme.colors.textPrimary,
                    modifier = Modifier.testTag(HomeEngagementBarTestTags.CURRENT_STREAK),
                )
                Text(
                    text = stringResource(R.string.engagement_streak_unit),
                    style = LearnRunTheme.typography.micro,
                    color = LearnRunTheme.colors.textSecondary,
                )
            }
        }
    }
}
