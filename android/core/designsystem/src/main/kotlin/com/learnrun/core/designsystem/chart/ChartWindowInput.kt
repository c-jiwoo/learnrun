package com.learnrun.core.designsystem.chart

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import com.learnrun.core.designsystem.R
import kotlin.math.abs

/** 가로 드래그는 창 이동, 길게 누른 뒤 드래그는 수치 탐색. 세로 제스처는 부모 스크롤에 넘긴다. */
@Composable
internal fun BoxScope.ChartWindowInput(
    plot: ChartPlot,
    chart: SyncedMetricChart,
    cursor: ChartCursorState,
    window: ChartTimeWindow,
    onWindowMoved: () -> Unit,
) {
    val currentPlot by rememberUpdatedState(plot)
    val currentChart by rememberUpdatedState(chart)
    val moved by rememberUpdatedState(onWindowMoved)
    val previous = stringResource(R.string.chart_pan_backward)
    val next = stringResource(R.string.chart_pan_forward)
    val hitRadius =
        with(androidx.compose.ui.platform.LocalDensity.current) {
            com.learnrun.core.designsystem.theme.LearnRunTheme.sizes.touchTarget
                .toPx() /
                2
        }

    fun select(px: Float) {
        val p = currentPlot
        if (p.bounds.width <= 0) return
        var x = p.xRange.min + ((px - p.bounds.left) / p.bounds.width).coerceIn(0f, 1f) * (p.xRange.max - p.xRange.min)
        // 짧은 누락 구간도 최소 터치 폭으로 고를 수 있다. 정확히 누른 구간을 우선한다.
        val direct = currentChart.interruptions.firstOrNull { x > it.start && x < it.end }
        val hit =
            direct ?: currentChart.interruptions
                .filter { it.end > p.xRange.min && it.start < p.xRange.max }
                .minByOrNull {
                    abs(p.position((it.start + it.end) / 2, p.yRange.min).x - px)
                }?.takeIf { abs(p.position((it.start + it.end) / 2, p.yRange.min).x - px) <= hitRadius }
        if (hit != null) x = (maxOf(hit.start, p.xRange.min) + minOf(hit.end, p.xRange.max)) / 2
        cursor.select(x, currentChart.key)
    }
    Box(
        Modifier
            .matchParentSize()
            .testTag("chart_input_${chart.key}")
            .semantics {
                onClick {
                    select(currentPlot.bounds.center.x)
                    true
                }
                customActions =
                    listOf(
                        CustomAccessibilityAction(previous) {
                            cursor.clear()
                            window.moveTo(window.start - window.span / 2)
                            moved()
                            true
                        },
                        CustomAccessibilityAction(next) {
                            cursor.clear()
                            window.moveTo(window.start + window.span / 2)
                            moved()
                            true
                        },
                    )
            }.pointerInput(window, cursor, hitRadius) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val origin = down.position
                    val originalStart = window.start
                    val originalSpan = window.span
                    var inspecting = false
                    var panning = false
                    var ended = false
                    val horizontal =
                        withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull false
                                if (change.isConsumed || event.changes.count { it.pressed } > 1) {
                                    ended = true
                                    return@withTimeoutOrNull false
                                }
                                if (!change.pressed) {
                                    select(change.position.x)
                                    ended = true
                                    return@withTimeoutOrNull false
                                }
                                val delta = change.position - origin
                                if (abs(delta.y) > viewConfiguration.touchSlop && abs(delta.y) >= abs(delta.x)) {
                                    ended = true
                                    return@withTimeoutOrNull false
                                }
                                if (abs(delta.x) > viewConfiguration.touchSlop) {
                                    change.consume()
                                    cursor.clear()
                                    if (currentPlot.bounds.width >
                                        0
                                    ) {
                                        window.moveTo(originalStart - delta.x / currentPlot.bounds.width * originalSpan)
                                    }
                                    moved()
                                    return@withTimeoutOrNull true
                                }
                            }
                            @Suppress("UNREACHABLE_CODE")
                            false
                        }
                    if (!ended) {
                        inspecting = horizontal == null
                        panning = horizontal == true
                        if (inspecting) select(origin.x)
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.isConsumed || event.changes.count { it.pressed } > 1) break
                            if (!change.pressed) break
                            change.consume()
                            if (inspecting) select(change.position.x)
                            if (panning && currentPlot.bounds.width > 0) {
                                cursor.clear()
                                window.moveTo(originalStart - (change.position.x - origin.x) / currentPlot.bounds.width * originalSpan)
                                moved()
                            }
                        }
                    }
                }
            },
    )
}
