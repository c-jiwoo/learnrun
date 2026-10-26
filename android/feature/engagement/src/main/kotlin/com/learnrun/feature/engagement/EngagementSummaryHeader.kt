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

object EngagementSummaryHeaderTestTags {
    const val TOTAL_XP = "engagement_summary_total_xp"
}

/**
 * 011 나의 기록 상단 요약(012 FR-005·FR-011, 시안 241:2). 누적 XP 칸을 그린다. 값은 012 `XpRepository.observeTotal()`이고
 * 홈 상단 [com.learnrun.feature.engagement.home.HomeEngagementBar]와 같은 값이다.
 */
@Composable
fun EngagementSummaryHeader(
    totalXp: Int,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm),
    ) {
        SummaryTile(label = stringResource(R.string.engagement_total_xp_label)) {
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
                modifier = Modifier.testTag(EngagementSummaryHeaderTestTags.TOTAL_XP),
            )
        }
    }
}

@Composable
internal fun RowScope.SummaryTile(
    label: String,
    value: @Composable RowScope.() -> Unit,
) {
    LearnRunCard(modifier = Modifier.weight(1f)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs),
            content = value,
        )
        Text(text = label, style = LearnRunTheme.typography.caption, color = LearnRunTheme.colors.textSecondary)
    }
}
