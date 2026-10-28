package com.learnrun.feature.engagement

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.engagement.StreakSummary
import com.learnrun.core.designsystem.R as DesignR

object EngagementSummaryHeaderTestTags {
    const val TOTAL_XP = "engagement_summary_total_xp"
    const val CURRENT_STREAK = "engagement_summary_current_streak"
    const val BEST_STREAK = "engagement_summary_best_streak"
    const val THIS_WEEK = "engagement_summary_this_week"
}

/**
 * 011 나의 기록 상단 요약(012 FR-005·FR-011, 시안 241:2). 누적 XP, 현재·최고 연속 기록, 이번 주 완료 수/빈도를 세 칸으로 그린다.
 * 값은 홈 상단 [com.learnrun.feature.engagement.home.HomeEngagementBar]와 같고, 이번 주 완료 수는 004 값을 그대로 쓴다(011 FR-009).
 * [streak]가 null이면(연속 기록 판정 전) XP 칸만 그린다.
 */
@Composable
fun EngagementSummaryHeader(
    totalXp: Int,
    modifier: Modifier = Modifier,
    streak: StreakSummary? = null,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm),
    ) {
        SummaryTile(label = stringResource(R.string.engagement_total_xp_label)) {
            Icon(
                painter = painterResource(DesignR.drawable.ic_lucide_zap),
                contentDescription = null,
                tint = LearnRunTheme.colors.warning,
                modifier = Modifier.size(LearnRunTheme.sizes.icon),
            )
            Text(
                text = formatCount(totalXp),
                style = LearnRunTheme.typography.numberMedium,
                color = LearnRunTheme.colors.textPrimary,
                modifier = Modifier.testTag(EngagementSummaryHeaderTestTags.TOTAL_XP),
            )
        }
        if (streak == null) return@Row
        SummaryTile(
            label = stringResource(R.string.engagement_best_streak, streak.bestStreak),
            labelModifier = Modifier.testTag(EngagementSummaryHeaderTestTags.BEST_STREAK),
        ) {
            Icon(
                painter = painterResource(DesignR.drawable.ic_lucide_flame),
                contentDescription = null,
                tint = LearnRunTheme.colors.danger.end,
                modifier = Modifier.size(LearnRunTheme.sizes.icon),
            )
            Text(
                text = stringResource(R.string.engagement_weeks, streak.currentStreak),
                style = LearnRunTheme.typography.numberMedium,
                color = LearnRunTheme.colors.textPrimary,
                modifier = Modifier.testTag(EngagementSummaryHeaderTestTags.CURRENT_STREAK),
            )
        }
        SummaryTile(label = stringResource(R.string.engagement_this_week_label)) {
            Text(
                text = weekProgress(streak),
                style = LearnRunTheme.typography.numberMedium,
                color = LearnRunTheme.colors.textPrimary,
                modifier = Modifier.testTag(EngagementSummaryHeaderTestTags.THIS_WEEK),
            )
        }
    }
}

/** "{완료}/{빈도}". 빈도를 넘으면 4/3처럼 실제 수를 보이고, 이번 주 안내가 없으면 빈도 자리에 "-"를 둔다. */
@Composable
internal fun weekProgress(streak: StreakSummary): String =
    stringResource(R.string.engagement_week_progress, streak.thisWeekCompleted, streak.thisWeekFrequency?.toString() ?: "-")

@Composable
internal fun RowScope.SummaryTile(
    label: String,
    labelModifier: Modifier = Modifier,
    value: @Composable RowScope.() -> Unit,
) {
    LearnRunCard(modifier = Modifier.weight(1f)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs),
            content = value,
        )
        Text(text = label, style = LearnRunTheme.typography.caption, color = LearnRunTheme.colors.textSecondary, modifier = labelModifier)
    }
}
