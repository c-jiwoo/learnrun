package com.learnrun.feature.engagement.home

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.designsystem.theme.LocalSkyContentColor
import com.learnrun.feature.engagement.R
import com.learnrun.feature.engagement.formatCount
import com.learnrun.core.designsystem.R as DesignR

object HomeEngagementBarTestTags {
    const val TOTAL_XP = "home_engagement_total_xp"
    const val CURRENT_STREAK = "home_engagement_current_streak"
}

/**
 * 004 홈 상단 보상 표시(012 FR-005·FR-011, 시안 190:2). 왼쪽에 누적 XP, 오른쪽에 "N주 연속"을 그린다. [currentStreak]가 null이면
 * (연속 기록 판정 전) 오른쪽을 비운다. 004 `StageHomeScreen`의 `topBarContent` slot에 들어가고
 * 값은 011 상단 [com.learnrun.feature.engagement.EngagementSummaryHeader]와 같다. 모양은 004 홈 머리 줄과 같다.
 * 글자는 하늘 위에 바로 놓이므로 홈이 넣어 준 [LocalSkyContentColor](보이는 하늘 지형의 onSky)로 쓴다. 없으면 기본 글자색이다.
 */
@Composable
fun HomeEngagementBar(
    totalXp: Int,
    modifier: Modifier = Modifier,
    currentStreak: Int? = null,
) {
    val colors = LearnRunTheme.colors
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        HeaderStat(
            icon = DesignR.drawable.ic_lucide_zap,
            iconTint = colors.warning,
            value = formatCount(totalXp),
            unit = stringResource(R.string.engagement_xp_unit),
            valueModifier = Modifier.testTag(HomeEngagementBarTestTags.TOTAL_XP),
        )
        if (currentStreak != null) {
            HeaderStat(
                icon = DesignR.drawable.ic_lucide_flame,
                iconTint = colors.danger.end,
                value = stringResource(R.string.engagement_weeks, currentStreak),
                unit = stringResource(R.string.engagement_streak_unit),
                valueModifier = Modifier.testTag(HomeEngagementBarTestTags.CURRENT_STREAK),
            )
        }
    }
}

/** 아이콘, 큰 숫자, 작은 단위. 숫자 글꼴 줄에 한글이 섞여도 줄 높이가 커지지 않게 숫자 줄 높이로 고정한다. */
@Composable
private fun HeaderStat(
    @DrawableRes icon: Int,
    iconTint: Color,
    value: String,
    unit: String,
    valueModifier: Modifier,
) {
    val colors = LearnRunTheme.colors
    val sky = LocalSkyContentColor.current
    val number = LearnRunTheme.typography.numberMedium
    val lineHeight = with(LocalDensity.current) { number.lineHeight.toDp() }
    Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), contentDescription = null, tint = iconTint, modifier = Modifier.size(LearnRunTheme.sizes.controlIcon))
        Text(
            text = value,
            style = number,
            color = if (sky.isSpecified) sky else colors.textPrimary,
            modifier = valueModifier.height(lineHeight).wrapContentHeight(unbounded = true),
        )
        Text(text = unit, style = LearnRunTheme.typography.labelSmall, color = if (sky.isSpecified) sky else colors.textStrong)
    }
}
