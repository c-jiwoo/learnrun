package com.learnrun.core.designsystem.chart

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.theme.LearnRunTheme

data class ChartBandLegend(
    val color: ChartBandColor,
    val label: String,
)

/** 배경 띠 범례 한 줄. 띠와 같은 색 칸(`sizes.icon`, `shapes.badge`)과 이름을 붙여 색만으로 구분하지 않게 한다. */
@Composable
fun ChartBandLegendItem(
    color: ChartBandColor,
    label: String,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs),
    ) {
        Box(
            Modifier
                .size(LearnRunTheme.sizes.icon)
                .background(colors.surface, LearnRunTheme.shapes.badge)
                .background(color.resolve(colors), LearnRunTheme.shapes.badge),
        )
        Text(label, style = LearnRunTheme.typography.caption, color = colors.textSecondary)
    }
}

@Preview(name = "띠 범례", showBackground = true)
@Composable
private fun ChartBandLegendPreview() {
    LearnRunTheme {
        androidx.compose.foundation.layout.Column {
            ChartBandColor.entries.forEach { ChartBandLegendItem(it, it.name) }
        }
    }
}
