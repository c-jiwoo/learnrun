package com.learnrun.core.designsystem.chart

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.component.keycap
import com.learnrun.core.designsystem.theme.LearnRunTheme
import kotlin.math.ceil
import kotlin.math.roundToInt

/** 끊김 시점과 관계없이 선택한 그래프 영역의 중앙에 안내를 표시한다. */
@Composable
internal fun BoxScope.SelectedChartNotice(
    chart: SyncedMetricChart,
    cursor: ChartCursorState,
    plot: ChartPlot,
    format: (Double) -> String,
) {
    val x = cursor.x ?: return
    if (cursor.activeKey != chart.key) return
    val interruption = chart.interruptions.firstOrNull { x > it.start && x < it.end }
    if (interruption == null) {
        // 끄는 동안 프레임마다 바뀌므로 측정·배치 없이 그린다(ChartCursorText).
        ChartCursorText(
            stringResource(R.string.chart_selected_time, format(x)),
            style = LearnRunTheme.typography.caption,
            color = LearnRunTheme.colors.textSecondary,
            modifier = Modifier.align(Alignment.TopEnd).fillMaxWidth().testTag(SyncedMetricChartsTestTags.CURSOR_TIME),
        )
        return
    }
    val paused = interruption.kind == ChartInterruptionKind.PAUSED
    val hint = interruption.hintRes()
    val gap = with(LocalDensity.current) { LearnRunTheme.spacing.md.roundToPx() }
    Popup(
        popupPositionProvider =
            NoticePosition(
                IntOffset(
                    plot.bounds.center.x
                        .roundToInt(),
                    plot.bounds.center.y
                        .roundToInt(),
                ),
                gap,
            ),
        onDismissRequest = cursor::clear,
        properties = PopupProperties(focusable = false),
    ) {
        ChartInterruptionCallout(
            paused = paused,
            timeText =
                stringResource(
                    R.string.chart_notice_time,
                    format(interruption.start),
                    format(interruption.end),
                    ceil(interruption.end - interruption.start).toInt(),
                ),
            detail = stringResource(hint),
            onClose = cursor::clear,
            modifier = Modifier.testTag("chart_notice_${chart.key}"),
            closeModifier = Modifier.testTag("chart_notice_close_${chart.key}"),
        )
    }
}

internal data class NoticePosition(
    val center: IntOffset,
    val gap: Int,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset =
        IntOffset(
            (anchorBounds.left + center.x - popupContentSize.width / 2).coerceIn(
                gap,
                (windowSize.width - gap - popupContentSize.width).coerceAtLeast(gap),
            ),
            (anchorBounds.top + center.y - popupContentSize.height / 2).coerceIn(
                gap,
                (windowSize.height - gap - popupContentSize.height).coerceAtLeast(gap),
            ),
        )
}

/** 연결이 없는 공백은 점선 문구를 사용하지 않는다. 경계는 원본 측정 범위에서 전달받는다. */
internal fun ChartInterruption.hintRes(): Int =
    when {
        kind == ChartInterruptionKind.PAUSED -> R.string.chart_pause_connection_hint
        canDrawBridge -> R.string.chart_gap_connection_hint
        gapPosition == ChartGapPosition.LEADING -> R.string.chart_leading_gap_hint
        gapPosition == ChartGapPosition.TRAILING -> R.string.chart_trailing_gap_hint
        else -> R.string.chart_unconnected_gap_hint
    }

/** 그래프 선택 안내. 앱의 inset 반경·흰 면·작은 lip과 상태 아이콘을 재사용한다. */
@Composable
internal fun ChartInterruptionCallout(
    paused: Boolean,
    timeText: String,
    detail: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    closeModifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val shape = LearnRunTheme.shapes.inset
    Column(
        modifier
            .widthIn(max = LearnRunTheme.sizes.chartNoticeWidth)
            .padding(spacing.xs)
            .keycap(shape, colors.cardLip, LearnRunTheme.elevation.option)
            .clip(shape)
            .background(colors.surface)
            .padding(start = spacing.md, end = spacing.xxs, top = spacing.xs, bottom = spacing.md)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(spacing.xxs),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Box(
                Modifier
                    .clip(LearnRunTheme.shapes.swatch)
                    .background(if (paused) colors.surfaceSunken else colors.warningBackground)
                    .padding(spacing.xs),
            ) {
                Icon(
                    painterResource(if (paused) R.drawable.ic_lucide_pause else R.drawable.ic_lucide_wifi_off),
                    contentDescription = null,
                    tint = if (paused) colors.textSecondary else colors.warningText,
                    modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
                Text(
                    stringResource(if (paused) R.string.chart_interruption_paused else R.string.chart_interruption_missing),
                    style = LearnRunTheme.typography.labelSmall,
                    color = colors.textPrimary,
                )
                Text(timeText, style = LearnRunTheme.typography.caption, color = colors.textSecondary)
            }
            IconButton(onClick = onClose, modifier = closeModifier.size(LearnRunTheme.sizes.touchTarget)) {
                Icon(
                    painterResource(R.drawable.ic_lucide_x),
                    stringResource(R.string.chart_close_selection),
                    modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
                    tint = colors.textSecondary,
                )
            }
        }
        Text(detail, modifier = Modifier.padding(end = spacing.sm), style = LearnRunTheme.typography.caption, color = colors.textSecondary)
    }
}

@Preview(name = "선택 안내 · 측정 끊김", widthDp = 270, showBackground = true)
@Composable
private fun MissingNoticePreview() {
    LearnRunTheme { ChartInterruptionCallout(false, "3:49 – 4:03 · 14초", "측정값이 없는 구간이에요", {}) }
}

@Preview(name = "선택 안내 · 일시정지", widthDp = 270, showBackground = true)
@Composable
private fun PausedNoticePreview() {
    LearnRunTheme { ChartInterruptionCallout(true, "6:00 – 6:30 · 30초", "멈춘 구간은 선을 잇지 않아요", {}) }
}

@Preview(name = "선택 안내 · 큰 글씨", widthDp = 320, fontScale = 1.5f, showBackground = true)
@Composable
private fun LargeNoticePreview() {
    MissingNoticePreview()
}
