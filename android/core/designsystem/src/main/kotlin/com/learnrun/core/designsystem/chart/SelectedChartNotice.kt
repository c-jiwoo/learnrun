package com.learnrun.core.designsystem.chart

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.theme.LearnRunTheme
import kotlin.math.ceil

/** 선택한 카드 위에만 나타나므로 아래 카드와 차트 좌표가 움직이지 않는다. */
@Composable
internal fun BoxScope.SelectedChartNotice(
    chart: SyncedMetricChart,
    cursor: ChartCursorState,
    format: (Double) -> String,
) {
    val x = cursor.x ?: return
    if (cursor.activeKey != chart.key) return
    val interruption = chart.interruptions.firstOrNull { x > it.start && x < it.end }
    if (interruption == null) {
        Text(
            stringResource(R.string.chart_selected_time, format(x)),
            style = LearnRunTheme.typography.caption,
            color = LearnRunTheme.colors.textSecondary,
            modifier = Modifier.align(Alignment.TopEnd).testTag(SyncedMetricChartsTestTags.CURSOR_TIME),
        )
        return
    }
    val paused = interruption.kind == ChartInterruptionKind.PAUSED
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val reason = stringResource(if (paused) R.string.chart_interruption_paused else R.string.chart_interruption_missing)
    val hint =
        when {
            paused -> R.string.chart_pause_connection_hint
            interruption.start <= 0 && interruption.bridgeStart == null -> R.string.chart_leading_gap_hint
            else -> R.string.chart_gap_connection_hint
        }
    LearnRunCard(
        modifier =
            Modifier.align(Alignment.TopEnd).fillMaxWidth(0.82f).testTag("chart_notice_${chart.key}").semantics {
                liveRegion =
                    LiveRegionMode.Polite
            },
        contentPadding = PaddingValues(horizontal = spacing.sm, vertical = spacing.xxs),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
                Text(reason, style = LearnRunTheme.typography.caption, color = if (paused) colors.textSecondary else colors.cautionText)
                Text(
                    stringResource(
                        R.string.chart_interruption_duration,
                        format(interruption.start),
                        format(interruption.end),
                        ceil(interruption.end - interruption.start).toInt(),
                    ),
                    style = LearnRunTheme.typography.caption,
                    color = colors.textPrimary,
                )
            }
            IconButton(onClick = cursor::clear, modifier = Modifier.testTag("chart_notice_close_${chart.key}")) {
                Icon(painterResource(R.drawable.ic_lucide_x), stringResource(R.string.chart_close_selection), tint = colors.textSecondary)
            }
        }
        Text(stringResource(hint), style = LearnRunTheme.typography.caption, color = colors.textSecondary)
    }
}
