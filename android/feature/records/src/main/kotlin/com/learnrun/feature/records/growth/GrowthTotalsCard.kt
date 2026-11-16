package com.learnrun.feature.records.growth

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunIconTile
import com.learnrun.core.designsystem.theme.IconTileColors
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.records.GrowthTotals
import com.learnrun.feature.records.R
import java.time.LocalDate

/**
 * 지금까지 달린 횟수·총 거리·승급 횟수를 같은 크기 타일 셋으로 보인다. 타일 안의 아이콘·숫자·이름은 가운데 맞춘다.
 * [since]는 화면이 넘겨 주지만 최종 시안에서 머리 오른쪽 시작 날짜를 뺐으므로 그리지 않는다.
 */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun GrowthTotalsCard(
    totals: GrowthTotals,
    since: LocalDate?,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    LearnRunCard(modifier.fillMaxWidth().testTag("growth_totals"), verticalArrangement = growthCardArrangement()) {
        GrowthCardHeader(stringResource(R.string.growth_totals_title))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
            val tile = Modifier.weight(1f)
            TotalTile(
                icon = R.drawable.growth_ic_shoe,
                iconColors = colors.tileBlue,
                number = totals.runCount.toString(),
                unit = stringResource(R.string.growth_unit_times),
                label = stringResource(R.string.growth_totals_runs),
                modifier = tile.testTag("growth_totals_runs"),
            )
            TotalTile(
                icon = R.drawable.growth_ic_flag,
                iconColors = colors.tileGreen,
                number = kmOneDecimal(totals.totalMeters),
                unit = stringResource(R.string.growth_unit_km),
                label = stringResource(R.string.growth_totals_distance),
                modifier = tile.testTag("growth_totals_distance"),
            )
            TotalTile(
                icon = R.drawable.growth_ic_star,
                iconColors = colors.tileViolet,
                number = totals.promotedCount.toString(),
                unit = stringResource(R.string.growth_unit_times),
                label = stringResource(R.string.growth_totals_promotions),
                modifier = tile.testTag("growth_totals_promotions"),
            )
        }
    }
}

@Composable
private fun TotalTile(
    @DrawableRes icon: Int,
    iconColors: IconTileColors,
    number: String,
    unit: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val typography = LearnRunTheme.typography
    val spacing = LearnRunTheme.spacing
    val description = "$label $number$unit"
    Column(
        modifier
            .clip(LearnRunTheme.shapes.inset)
            .background(colors.field)
            .padding(spacing.md)
            .clearAndSetSemantics { contentDescription = description },
        verticalArrangement = Arrangement.spacedBy(spacing.xxs),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LearnRunIconTile(icon, iconColors, size = LearnRunTheme.sizes.iconKey, shape = LearnRunTheme.shapes.iconKey)
        Spacer(Modifier.height(spacing.xxs))
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.xxs)) {
            Text(
                number,
                Modifier.alignByBaseline(),
                style = typography.numberCard,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(unit, Modifier.alignByBaseline(), style = typography.labelSmall, color = colors.textSecondary, maxLines = 1)
        }
        Text(label, style = typography.caption, color = colors.textSecondary, textAlign = TextAlign.Center, maxLines = 1)
    }
}

@Preview(name = "누적 기록", widthDp = 390)
@Composable
private fun GrowthTotalsCardPreview() {
    GrowthCardPreview {
        GrowthTotalsCard(GrowthTotals(runCount = 14, totalMeters = 52_300.0, promotedCount = 3), LocalDate.of(2026, 9, 20))
    }
}

@Preview(name = "누적 기록 · 기록 1개", widthDp = 390)
@Composable
private fun GrowthTotalsCardNoSincePreview() {
    GrowthCardPreview {
        GrowthTotalsCard(GrowthTotals(runCount = 1, totalMeters = 2_480.0, promotedCount = 0), since = null)
    }
}
