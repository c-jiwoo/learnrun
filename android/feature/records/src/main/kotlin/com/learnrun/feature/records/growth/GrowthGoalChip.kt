package com.learnrun.feature.records.growth

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.feature.records.R

/**
 * 목표 칩 "[시간 고정] 30분", "[거리 고정] 5km". 시간 고정은 보라, 거리 고정은 초록, 이전 규칙 달리는 거리는 회색이다.
 * [axis]는 성장세 축(`GrowthSeriesBuilder.growthAxis`)이다. [dimmed]면 바꾸기 전 목표처럼 흐리게 둔다.
 */
@Composable
internal fun GrowthGoalChip(
    axis: Axis,
    goal: Goal,
    modifier: Modifier = Modifier,
    dimmed: Boolean = false,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val shape = LearnRunTheme.shapes.swatch
    val (label, background, mark, value) =
        when (axis) {
            Axis.DURATION -> {
                ChipColors(R.string.growth_axis_duration, colors.selectedSurface, colors.primary.mid, colors.primaryText)
            }

            Axis.RECORD -> {
                ChipColors(R.string.growth_axis_distance_fixed, colors.successBackground, colors.success, colors.successText)
            }

            else -> {
                ChipColors(R.string.growth_axis_previous_distance, colors.surfaceSunken, colors.textSecondary, colors.textStrong)
            }
        }
    Row(
        modifier
            .alpha(if (dimmed) DIMMED_ALPHA else 1f)
            .clip(shape)
            .background(background)
            .padding(start = spacing.xxs, end = spacing.sm, top = spacing.xxs, bottom = spacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        Text(
            stringResource(label),
            Modifier
                .clip(shape)
                .background(mark)
                .padding(horizontal = spacing.xxs),
            style = LearnRunTheme.typography.micro,
            color = colors.onAccent,
        )
        Text(goalChipValue(axis, goal), style = LearnRunTheme.typography.numberSmall, color = value)
    }
}

private data class ChipColors(
    val label: Int,
    val background: Color,
    val mark: Color,
    val value: Color,
)

private const val DIMMED_ALPHA = 0.55f
