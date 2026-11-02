package com.learnrun.core.designsystem.chart

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.component.LearnRunSwitch
import com.learnrun.core.designsystem.theme.LearnRunTheme

/** 현재 시각 구간과 5분·10분 선택을 한 줄로 제공한다. */
@Composable
fun ChartTimeControls(
    rangeText: String,
    tenMinutes: Boolean,
    onTenMinutesChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val style = LearnRunTheme.typography.caption
    val label = stringResource(R.string.chart_time_window_accessibility)
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs),
    ) {
        Text(rangeText, style = style, color = colors.textPrimary, modifier = Modifier.weight(1f).testTag("chart_time_range"))
        Text(
            stringResource(R.string.chart_five_minutes),
            style = style,
            color = if (tenMinutes) colors.textSecondary else colors.primaryText,
        )
        LearnRunSwitch(
            checked = tenMinutes,
            onCheckedChange = onTenMinutesChange,
            modifier = Modifier.testTag("chart_time_toggle").semantics { contentDescription = label },
        )
        Text(
            stringResource(R.string.chart_ten_minutes),
            style = style,
            color = if (tenMinutes) colors.primaryText else colors.textSecondary,
        )
    }
}

@Preview(name = "지표 시간 · 5분", widthDp = 320)
@Composable
private fun FiveMinuteWindowPreview() {
    LearnRunTheme { ChartTimeControls("시간  10:49 – 15:49", false, {}) }
}

@Preview(name = "지표 시간 · 10분", widthDp = 390)
@Composable
private fun TenMinuteWindowPreview() {
    LearnRunTheme { ChartTimeControls("시간  10:49 – 20:49", true, {}) }
}
