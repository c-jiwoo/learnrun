package com.learnrun.core.designsystem.route

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.theme.LearnRunTheme

object RoutePaceLegendTestTags {
    const val LEGEND = "route_pace_legend"
}

/** 경로 구간 색 범례. 느림·목표 범위·빠름을 색 선과 이름으로 함께 보인다. */
@Composable
fun RoutePaceLegend(modifier: Modifier = Modifier) {
    val spacing = LearnRunTheme.spacing
    val colors = routeToneColors()
    Row(
        modifier = modifier.testTag(RoutePaceLegendTestTags.LEGEND),
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(
            RoutePaceTone.SLOW to R.string.route_pace_slow,
            RoutePaceTone.IN_RANGE to R.string.route_pace_in_range,
            RoutePaceTone.FAST to R.string.route_pace_fast,
        ).forEach { (tone, label) ->
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(width = LearnRunTheme.sizes.routeMarker, height = LearnRunTheme.sizes.routeLine)
                        .clip(LearnRunTheme.shapes.pill)
                        .background(colors.getValue(tone)),
                )
                Text(stringResource(label), style = LearnRunTheme.typography.caption, color = LearnRunTheme.colors.textSecondary)
            }
        }
    }
}

@Preview
@Composable
private fun RoutePaceLegendPreview() {
    LearnRunTheme { RoutePaceLegend() }
}
