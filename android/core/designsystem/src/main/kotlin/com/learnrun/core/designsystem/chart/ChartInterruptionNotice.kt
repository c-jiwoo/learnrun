package com.learnrun.core.designsystem.chart

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.theme.LearnRunTheme
import kotlin.math.ceil

@Composable
internal fun ChartInterruptionNotices(
    interruptions: List<ChartInterruption>,
    format: (Double) -> String,
) {
    interruptions.forEach { interruption ->
        val paused = interruption.kind == ChartInterruptionKind.PAUSED
        val color = if (paused) LearnRunTheme.colors.textSecondary else LearnRunTheme.colors.cautionText
        Row(
            horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painterResource(if (paused) R.drawable.ic_lucide_pause else R.drawable.ic_lucide_wifi_off),
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
            )
            Text(
                stringResource(
                    R.string.chart_interruption_summary,
                    format(interruption.start),
                    format(interruption.end),
                    stringResource(if (paused) R.string.chart_interruption_paused else R.string.chart_interruption_missing),
                    ceil(interruption.end - interruption.start).toInt(),
                ),
                style = LearnRunTheme.typography.caption,
                color = color,
            )
        }
    }
}

@Composable
internal fun CursorInterruption(
    chart: SyncedMetricChart,
    cursor: ChartCursorState,
) {
    if (chart.interruptions.isEmpty()) return
    val hints =
        listOf(
            stringResource(R.string.chart_interruption_select_hint),
            stringResource(R.string.chart_interruption_pause_hint),
            stringResource(R.string.chart_interruption_missing_hint),
        )
    val x = cursor.x
    val interruption = chart.interruptions.firstOrNull { x != null && x > it.start && x < it.end }
    val text =
        when (interruption?.kind) {
            ChartInterruptionKind.PAUSED -> hints[1]
            ChartInterruptionKind.MISSING -> hints[2]
            null -> hints[0]
        }
    val style = LearnRunTheme.typography.caption
    val color = LearnRunTheme.colors.textSecondary
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    // 사유가 바뀌어도 차트와 아래 카드가 움직이지 않도록 실제 글꼴·폭으로 최대 높이를 확보한다.
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = with(density) { maxWidth.roundToPx().coerceAtLeast(1) }
        val height =
            remember(hints, style, width, density) {
                with(density) {
                    hints.maxOf { measurer.measure(it, style, constraints = Constraints(maxWidth = width)).size.height }.toDp()
                }
            }
        Text(text, style = style, color = color, modifier = Modifier.heightIn(min = height))
    }
}
