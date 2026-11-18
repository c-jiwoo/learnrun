package com.learnrun.feature.records.growth

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import com.learnrun.core.designsystem.chart.ChartAxis
import com.learnrun.core.designsystem.chart.ChartPlot
import com.learnrun.core.designsystem.chart.ChartPoint
import com.learnrun.core.designsystem.chart.ChartRange
import com.learnrun.core.designsystem.chart.LineChart
import com.learnrun.core.designsystem.chart.LineChartSeries
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.keycap
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.records.GrowthMetric
import com.learnrun.core.domain.records.GrowthPoint
import com.learnrun.core.domain.records.GrowthStartGoal
import com.learnrun.core.domain.records.GrowthValueState
import com.learnrun.feature.records.R
import com.learnrun.feature.records.durationText
import com.learnrun.feature.records.judgementTextRes
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * 성장 곡선. 최근 8번까지 보이고, 옆으로 밀면 이전 8번을 본다. 점을 누르면 그 점 위에 날짜·값·통과 여부 말풍선이 뜬다.
 * 값이 아직 없으면 흐린 예시 선과 첫 스테이지 목표 선으로 자리를 잡아 둔다([startGoal]이 없으면 목표 선은 뺀다).
 */
@Composable
internal fun GrowthChartCard(
    track: GrowthTrack,
    startGoal: GrowthStartGoal?,
) {
    LearnRunCard(Modifier.fillMaxWidth().testTag("growth_chart_card"), verticalArrangement = growthCardArrangement()) {
        GrowthCardHeader(stringResource(R.string.growth_chart_title))
        if (track.values.isEmpty()) {
            GrowthChartPreview(track, startGoal)
        } else {
            GrowthChartPages(track)
        }
    }
}

@Composable
private fun GrowthChartPages(track: GrowthTrack) {
    val spacing = LearnRunTheme.spacing
    // 계산 중인 기록은 아직 값도 실패도 아니므로 점을 찍지 않고 선도 끊지 않는다.
    // 고정 시간을 못 채운 기록도 멈출 때까지 달린 거리가 없으면 같은 식으로 뺀다.
    val points =
        remember(track.points) {
            track.points.filter {
                it.valueState != GrowthValueState.CALCULATING &&
                    !(it.valueState == GrowthValueState.INCOMPLETE && it.chartValue == null)
            }
        }
    val pageCount = max(1, (points.size + PAGE_SIZE - 1) / PAGE_SIZE)
    // 동기화나 새 기록으로 점이 바뀌어도 보던 쪽과 고른 점을 그대로 둔다. 다른 계열을 그릴 때만 처음으로 돌아간다.
    var page by rememberSaveable(track.axis, track.fixedDurationMs, track.targetDistanceMeters) { mutableIntStateOf(0) }
    var selectedId by remember(track.axis, track.fixedDurationMs, track.targetDistanceMeters) { mutableStateOf<Id?>(null) }
    LaunchedEffect(points, pageCount) {
        if (page > pageCount - 1) page = pageCount - 1
        if (selectedId != null && points.none { it.sourceRunId == selectedId }) selectedId = null
    }
    var plot by remember { mutableStateOf<ChartPlot?>(null) }
    val current = page.coerceIn(0, pageCount - 1)
    val end = points.size - current * PAGE_SIZE
    val shown = points.subList(max(0, end - PAGE_SIZE), end)
    val selected = shown.firstOrNull { it.sourceRunId == selectedId }
    val latest = track.values.lastOrNull()
    val highlighted = selected ?: latest?.takeIf { it in shown }
    val title = stringResource(R.string.growth_chart_title)
    // y 눈금 글자는 그리기 단계에서 만들어 지므로 "4.5km" 형식을 미리 받아 둔다.
    val kmLabel = stringResource(R.string.growth_km, KM_SLOT)
    val swipe = with(LocalDensity.current) { spacing.xxl.toPx() }
    // 그릴 점이 하나뿐이면 곡선 대신 내 첫 점과 다음 기록 자리를 보인다(US3, 2026-11-17).
    val single = points.size == 1
    Box(
        Modifier
            .fillMaxWidth()
            .pointerInput(pageCount) {
                var drag = 0f
                detectHorizontalDragGestures(
                    onDragStart = { drag = 0f },
                    onDragEnd = {
                        // 오른쪽으로 밀면 이전 기록, 왼쪽으로 밀면 최근 기록으로 돌아온다.
                        if (drag > swipe && page < pageCount - 1) {
                            page += 1
                            selectedId = null
                        } else if (drag < -swipe && page > 0) {
                            page -= 1
                            selectedId = null
                        }
                    },
                ) { change, amount ->
                    change.consume()
                    drag += amount
                }
            },
    ) {
        LineChart(
            series =
                valueRuns(shown).mapIndexed { run, indices ->
                    LineChartSeries(
                        key = "growth_$run",
                        label = title,
                        points =
                            indices.map { index ->
                                val point = shown[index]
                                ChartPoint(index.toDouble(), point.chartValue, monthDayText(point.date()))
                            },
                        connectPoints = track.connectPoints,
                    )
                },
            contentDescription = title,
            modifier = Modifier.testTag("growth_chart"),
            xAxis =
                ChartAxis(
                    // 점이 하나뿐이면 오른쪽에 다음 기록 자리를 비워 둔다.
                    range = xRange(if (single) 2 else shown.size),
                    formatter = { dotDate(shown[nearestIndex(shown.size, it)].date()) },
                ),
            yAxis =
                ChartAxis(
                    range = valueRange(shown),
                    formatter = {
                        if (track.isTimeValue) {
                            durationText(it.roundToLong())
                        } else {
                            kmLabel
                                .replace(KM_SLOT, String.format(Locale.US, "%.1f", it / METERS_PER_KM))
                        }
                    },
                    reversed = track.metric.lowerIsBetter,
                ),
            showMarkers = false,
            // 점·말풍선은 차트 바깥 층에 그려 차트 가장자리에서 둘레나 말풍선이 잘리지 않게 한다.
            overlay = { drawn -> SideEffect { if (plot != drawn) plot = drawn } },
        )
        plot?.let { drawn ->
            val centers = remember(drawn, shown) { markCenters(drawn, shown) }
            if (single) GrowthNextSlot(drawn, centers.first())
            GrowthChartMarks(centers, shown, highlighted, track.connectPoints) { index ->
                selectedId = index?.let { shown[it].sourceRunId }
            }
            selected?.let { point ->
                GrowthPointTooltip(track.metric, point, centers[shown.indexOf(point)])
            }
        }
    }
    if (pageCount > 1) {
        Text(
            stringResource(R.string.growth_chart_swipe),
            style = LearnRunTheme.typography.caption,
            color = LearnRunTheme.colors.textDisabled,
        )
    }
}

/**
 * 점을 그린다. 실패(시간을 못 채운 기록 포함)는 빈 점, 측정 정보가 없는 기록은 앞뒤 점을 잇는 점선 위의 작은 회색 빈 점이다.
 * 강조한 점(고른 점, 없으면 가장 최근 점)은 크게 그리고 둘레를 둔다.
 */
@Composable
private fun BoxScope.GrowthChartMarks(
    centers: List<Offset>,
    shown: List<GrowthPoint>,
    highlighted: GrowthPoint?,
    connect: Boolean,
    onSelect: (Int?) -> Unit,
) {
    val colors = LearnRunTheme.colors
    val sizes = LearnRunTheme.sizes
    val spacing = LearnRunTheme.spacing
    val density = LocalDensity.current
    val radius = with(density) { sizes.chartMarker.toPx() / 2 }
    val hit = with(density) { sizes.touchTarget.toPx() / 2 }
    Canvas(
        Modifier
            .matchParentSize()
            .testTag("growth_chart_marks")
            .pointerInput(centers) {
                detectTapGestures { tap ->
                    val nearest = centers.indices.minByOrNull { (centers[it] - tap).getDistance() }
                    onSelect(nearest?.takeIf { (centers[it] - tap).getDistance() <= hit })
                }
            },
    ) {
        val stroke = sizes.chartStroke.toPx()
        if (connect) {
            val dash = PathEffect.dashPathEffect(floatArrayOf(spacing.xxs.toPx(), spacing.xs.toPx()))
            val valued = shown.indices.filter { shown[it].plotted }
            valued.zipWithNext().filter { (a, b) -> b - a > 1 }.forEach { (a, b) ->
                drawLine(colors.primaryText, centers[a], centers[b], stroke, StrokeCap.Round, pathEffect = dash)
            }
        }
        val selectedRadius = sizes.iconSmall.toPx() / 2
        val halo = sizes.controlIcon.toPx() / 2
        shown.forEachIndexed { index, point ->
            val center = centers[index]
            val hollow =
                !point.plotted ||
                    point.judgementState == JudgementStatus.FAILED ||
                    point.valueState == GrowthValueState.INCOMPLETE
            val color = if (point.plotted) colors.primaryText else colors.textDisabled
            val size = if (point == highlighted) selectedRadius else radius
            if (point == highlighted) drawCircle(color.copy(alpha = HALO_ALPHA), halo, center)
            drawCircle(color, size, center)
            if (hollow) {
                drawCircle(colors.surface, size - stroke, center)
            } else if (point == highlighted) {
                drawCircle(colors.surface, size, center, style = Stroke(stroke))
            }
        }
    }
}

/**
 * 점이 하나뿐일 때 오른쪽 다음 기록 자리. 흐린 점선과 점선 빈 원, 그 아래 "다음 기록"을 둔다.
 * 다음 값을 예상하지 않으므로 빈 원은 값 자리가 아니라 첫 점보다 조금 위의 그림 자리다.
 */
@Composable
private fun BoxScope.GrowthNextSlot(
    plot: ChartPlot,
    first: Offset,
) {
    val colors = LearnRunTheme.colors
    val sizes = LearnRunTheme.sizes
    val spacing = LearnRunTheme.spacing
    val density = LocalDensity.current
    val slot = Offset(plot.position(1.0, plot.yRange.min).x, first.y - plot.bounds.height * NEXT_SLOT_RISE)
    // 빈 원은 강조한 첫 점과 같은 크기로 둔다.
    val radius = with(density) { sizes.iconSmall.toPx() / 2 }
    val gap = with(density) { spacing.xs.toPx() }
    Canvas(Modifier.matchParentSize().testTag("growth_chart_next_slot")) {
        val dash = PathEffect.dashPathEffect(floatArrayOf(spacing.xs.toPx(), spacing.xs.toPx()))
        // 선은 빈 원 테두리에서 멈춘다.
        val toward = slot - first
        val end = slot - toward / toward.getDistance() * radius
        drawLine(colors.controlBorder, first, end, sizes.chartGapStroke.toPx(), StrokeCap.Round, pathEffect = dash)
        drawCircle(colors.surface, radius, slot)
        // 둘레를 12칸으로 나눠 촘촘한 점선 원을 그린다.
        val step = (2 * Math.PI * radius / NEXT_SLOT_DASHES).toFloat()
        drawCircle(
            colors.textDisabled,
            radius,
            slot,
            style = Stroke(sizes.chartStroke.toPx() / 2, pathEffect = PathEffect.dashPathEffect(floatArrayOf(step / 2, step / 2))),
        )
    }
    Text(
        stringResource(R.string.growth_chart_next_record),
        Modifier.layout { measurable, constraints ->
            val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
            layout(placeable.width, placeable.height) {
                placeable.place((slot.x - placeable.width / 2f).roundToInt(), (slot.y + radius + gap).roundToInt())
            }
        },
        style = LearnRunTheme.typography.caption,
        color = colors.textSecondary,
    )
}

/** 값이 있는 점은 값 위치, 값이 없는 점은 앞뒤 값 있는 점을 잇는 선 위(한쪽만 있으면 그 높이)에 둔다. */
private fun markCenters(
    plot: ChartPlot,
    shown: List<GrowthPoint>,
): List<Offset> {
    val valued = shown.indices.filter { shown[it].plotted }

    fun at(index: Int): Offset = plot.position(index.toDouble(), shown[index].chartValue!!)
    return shown.indices.map { index ->
        if (shown[index].plotted) return@map at(index)
        val x = plot.position(index.toDouble(), plot.yRange.min).x
        val before = valued.lastOrNull { it < index }
        val after = valued.firstOrNull { it > index }
        val y =
            when {
                before != null && after != null -> {
                    val a = at(before)
                    val b = at(after)
                    a.y + (b.y - a.y) * (index - before) / (after - before)
                }

                before != null -> {
                    at(before).y
                }

                after != null -> {
                    at(after).y
                }

                else -> {
                    plot.bounds.center.y
                }
            }
        Offset(x, y)
    }
}

/** 값이 이어진 구간마다 따로 선을 그린다. 값이 없는 점을 사이에 둔 구간은 [GrowthChartMarks]가 점선으로 잇는다. */
private fun valueRuns(shown: List<GrowthPoint>): List<List<Int>> {
    val runs = mutableListOf<MutableList<Int>>()
    var open = false
    shown.forEachIndexed { index, point ->
        if (point.plotted) {
            if (!open) runs += mutableListOf<Int>()
            runs.last() += index
            open = true
        } else {
            open = false
        }
    }
    return runs
}

/** 고른 점 위의 말풍선. "10.13  3.95km  [통과]". 카드 가장자리에서는 안쪽으로 밀고 꼬리만 점을 가리킨다. */
@Composable
private fun GrowthPointTooltip(
    metric: GrowthMetric,
    point: GrowthPoint,
    center: Offset,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val typography = LearnRunTheme.typography
    val density = LocalDensity.current
    val tailHeight = with(density) { spacing.xs.toPx() }
    val tailTop = center.y - with(density) { LearnRunTheme.sizes.controlIcon.toPx() / 2 } - tailHeight
    val value = point.chartValue
    val valueText = if (value != null) growthValueText(metric, value) else stringResource(R.string.growth_value_missing_info)
    Row(
        Modifier
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                layout(placeable.width, placeable.height) {
                    val x = (center.x - placeable.width / 2f).coerceIn(0f, max(0f, (constraints.maxWidth - placeable.width).toFloat()))
                    placeable.place(x.roundToInt(), (tailTop - placeable.height).roundToInt())
                }
            }.clip(LearnRunTheme.shapes.badge)
            .background(colors.inverseSurface)
            .padding(horizontal = spacing.sm, vertical = spacing.xs)
            .testTag("growth_point_tooltip"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        Text(dotDate(point.date()), style = typography.caption, color = colors.controlBorder)
        Text(valueText, style = if (value != null) typography.numberSmall else typography.labelSmall, color = colors.onAccent)
        judgementTextRes(point.judgementState)?.let { res ->
            Text(
                stringResource(res),
                Modifier
                    .clip(LearnRunTheme.shapes.pill)
                    .background(if (point.judgementState == JudgementStatus.PASSED) colors.success else colors.textDisabled)
                    .padding(horizontal = spacing.xs),
                style = typography.micro,
                color = colors.onAccent,
            )
        }
    }
    Canvas(
        Modifier
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                layout(placeable.width, placeable.height) {
                    placeable.place((center.x - placeable.width / 2f).roundToInt(), tailTop.roundToInt())
                }
            }.size(spacing.md, spacing.xs),
    ) {
        drawPath(
            Path().apply {
                moveTo(0f, 0f)
                lineTo(size.width, 0f)
                lineTo(size.width / 2, size.height)
                close()
            },
            colors.inverseSurface,
        )
    }
}

/**
 * 기록이 아직 없을 때. 첫 스테이지 목표 둘레로 y 눈금 셋과 목표 점선을 긋고, 흐린 예시 선 위 아래쪽에 기다리는 말을 둔다.
 * 시간 고정은 0.5km 간격, 거리 고정은 2분 간격이고 빠를수록 위다. [startGoal]이 없으면 눈금과 목표 선 없이 예시 선과 말만 둔다.
 */
@Composable
private fun GrowthChartPreview(
    track: GrowthTrack,
    startGoal: GrowthStartGoal?,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val sizes = LearnRunTheme.sizes
    val typography = LearnRunTheme.typography
    // 완주 전 안내는 완주 기록 계열만 쓴다. 시간 눈금은 완주 기록·이어 달린 시간이다.
    val record = track.metric == GrowthMetric.RECORD_ACTUAL
    val time = track.isTimeValue
    val scale =
        startGoal?.goal?.let { goal ->
            when (track.metric) {
                GrowthMetric.RECORD_ACTUAL -> goal.targetTimeMs?.let(::recordPreviewScale)
                GrowthMetric.CONTINUOUS_TIME -> goal.durationMs?.let(::durationPreviewScale)
                else -> goal.distanceMeters?.let(::distancePreviewScale)
            }
        }
    val goalText = scale?.let { if (time) durationText(it.goal.roundToLong()) else kmText(it.goal) }
    val tickTexts =
        scale
            ?.ticks
            ?.map { value ->
                if (time) {
                    durationText(value.roundToLong())
                } else {
                    stringResource(R.string.growth_km, String.format(Locale.US, "%.1f", value / METERS_PER_KM))
                }
            }.orEmpty()
    // 실제 차트의 y 눈금 글자와 같은 글꼴·색이다.
    val tickStyle = typography.caption
    val measurer = rememberTextMeasurer()
    val tickLabels = remember(tickTexts, tickStyle) { tickTexts.map { measurer.measure(it, tickStyle) } }
    Box(
        Modifier
            .fillMaxWidth()
            .height(sizes.chartHeight)
            .testTag("growth_chart_preview"),
    ) {
        Canvas(Modifier.matchParentSize()) {
            val gap = spacing.sm.toPx()
            val left = tickLabels.maxOfOrNull { it.size.width + gap } ?: spacing.lg.toPx()
            val right = size.width - spacing.xs.toPx()
            val top = size.height * PREVIEW_TICK_TOP
            val bottom = size.height * PREVIEW_TICK_BOTTOM
            if (scale != null) {
                scale.ticks.forEachIndexed { index, value ->
                    val y = top + (bottom - top) * scale.fraction(value)
                    drawLine(colors.line, Offset(left, y), Offset(right, y), sizes.chartStroke.toPx() / 2)
                    val label = tickLabels[index]
                    drawText(label, colors.textSecondary, Offset(0f, y - label.size.height / 2f))
                }
            }
            val sampleStart = left + spacing.xs.toPx()
            val sampleWidth = right - spacing.lg.toPx() - sampleStart
            val sample =
                Path().apply {
                    GHOST_LINE.forEachIndexed { index, fraction ->
                        val x = sampleStart + sampleWidth * index / (GHOST_LINE.size - 1)
                        val y = size.height * fraction
                        if (index == 0) moveTo(x, y) else lineTo(x, y)
                    }
                }
            drawPath(
                sample,
                colors.controlBorder,
                style =
                    Stroke(
                        sizes.chartGapStroke.toPx(),
                        cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(spacing.xs.toPx(), spacing.xs.toPx())),
                    ),
            )
            if (scale != null) {
                val y = top + (bottom - top) * scale.fraction(scale.goal)
                drawLine(
                    colors.primaryText.copy(alpha = GOAL_LINE_ALPHA),
                    Offset(left, y),
                    Offset(right, y),
                    sizes.chartStroke.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(spacing.xxs.toPx(), spacing.xxs.toPx())),
                )
            }
            val first = Offset(sampleStart, size.height * GHOST_LINE.first())
            drawCircle(colors.controlBorder, sizes.chartMarker.toPx() / 2 + sizes.chartStroke.toPx(), first)
            drawCircle(colors.surface, sizes.chartMarker.toPx() / 2, first)
        }
        if (startGoal != null && scale != null && goalText != null) {
            val gap = with(LocalDensity.current) { spacing.xxs.toPx() }
            Text(
                stringResource(R.string.growth_preview_goal, startGoal.stageNumber, goalText),
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = spacing.xs)
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints)
                        val height = constraints.maxHeight
                        val top = height * PREVIEW_TICK_TOP
                        val lineY = top + (height * PREVIEW_TICK_BOTTOM - top) * scale.fraction(scale.goal)
                        layout(placeable.width, placeable.height) {
                            placeable.place(0, (lineY - placeable.height - gap).roundToInt())
                        }
                    },
                style = typography.labelSmall,
                color = colors.accentText,
            )
        }
        val title =
            if (record) {
                stringResource(R.string.growth_preview_wait_finish)
            } else {
                stringResource(R.string.growth_preview_wait_challenge)
            }
        val shape = LearnRunTheme.shapes.inset
        Text(
            title,
            Modifier
                .align(Alignment.TopCenter)
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    layout(placeable.width, placeable.height) {
                        placeable.place(0, (constraints.maxHeight * MESSAGE_CENTER - placeable.height / 2f).roundToInt())
                    }
                }.fillMaxWidth(MESSAGE_WIDTH)
                .keycap(shape, colors.surface, LearnRunTheme.elevation.option)
                .clip(shape)
                .background(colors.surface)
                .padding(spacing.md)
                .testTag("growth_chart_preview_message"),
            style = typography.label,
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
        )
    }
}

/** 미리보기 y 눈금. [ticks]는 위에서 아래 순서이고, [fraction]은 맨 위 눈금이 0, 맨 아래 눈금이 1이다. */
private class PreviewScale(
    val ticks: List<Double>,
    val goal: Double,
) {
    fun fraction(value: Double): Float = ((ticks.first() - value) / (ticks.first() - ticks.last())).toFloat()
}

/** 0.5km 간격. 목표 바로 위 0.5km 배수를 맨 위로 둔다(4.15km -> 4.5, 4.0, 3.5km). */
private fun distancePreviewScale(meters: Double): PreviewScale {
    val top = (floor(meters / PREVIEW_KM_STEP) + 1) * PREVIEW_KM_STEP
    return PreviewScale(listOf(top, top - PREVIEW_KM_STEP, top - PREVIEW_KM_STEP * 2), meters)
}

/** 2분 간격, 길수록 위. 목표 바로 위 2분 배수를 맨 위로 둔다(9:00 -> 10:00, 8:00, 6:00). */
private fun durationPreviewScale(ms: Long): PreviewScale {
    val top = (floor(ms / PREVIEW_TIME_STEP) + 1) * PREVIEW_TIME_STEP
    return PreviewScale(listOf(top, top - PREVIEW_TIME_STEP, top - PREVIEW_TIME_STEP * 2), ms.toDouble())
}

/** 2분 간격, 빠를수록 위. 목표 바로 앞 2분 배수를 맨 위로 둔다(43:53 -> 42:00, 44:00, 46:00). */
private fun recordPreviewScale(ms: Long): PreviewScale {
    val top = floor(ms / PREVIEW_TIME_STEP) * PREVIEW_TIME_STEP
    return PreviewScale(listOf(top, top + PREVIEW_TIME_STEP, top + PREVIEW_TIME_STEP * 2), ms.toDouble())
}

/**
 * 차트에 찍는 높이. 값이 있으면 그 값, 고정 시간을 못 채운 기록은 멈출 때까지 달린 거리다.
 * 측정 정보가 없는 기록은 null이라 앞뒤 점 사이 점선 위에 둔다.
 */
private val GrowthPoint.chartValue: Double?
    get() =
        when {
            hasValue -> value
            valueState == GrowthValueState.INCOMPLETE -> partialDistanceMeters
            else -> null
        }

private val GrowthPoint.plotted: Boolean get() = chartValue != null

private fun xRange(count: Int): ChartRange =
    if (count <= 1) ChartRange(-X_PADDING * 2, X_PADDING * 2) else ChartRange(-X_PADDING, count - 1 + X_PADDING)

private fun valueRange(points: List<GrowthPoint>): ChartRange {
    val values = points.mapNotNull { it.chartValue }
    val min = values.minOrNull() ?: 0.0
    val maxValue = values.maxOrNull() ?: 1.0
    val span = maxValue - min
    val pad = if (span > 0) span * Y_PADDING else max(abs(maxValue) * Y_PADDING_SINGLE, 1.0)
    return ChartRange(min - pad, maxValue + pad)
}

private const val PAGE_SIZE = 8
private const val KM_SLOT = "{km}"

// 마지막 점의 둘레가 plot 오른쪽 끝에 붙지 않도록 x 양끝에 반 칸 가까이 여유를 둔다.
private const val X_PADDING = 0.45
private const val Y_PADDING = 0.2
private const val Y_PADDING_SINGLE = 0.05
private const val HALO_ALPHA = 0.18f

// 다음 기록 빈 원을 첫 점보다 그림 높이의 이만큼 위에 둔다(시안 H-B).
private const val NEXT_SLOT_RISE = 0.12f
private const val NEXT_SLOT_DASHES = 12
private const val GOAL_LINE_ALPHA = 0.7f

// 미리보기 비율은 시안(높이 150 중 눈금 20·70·120, 안내 상자 가운데 105)을 따른다.
private const val PREVIEW_TICK_TOP = 0.13f
private const val PREVIEW_TICK_BOTTOM = 0.8f
private const val MESSAGE_CENTER = 0.7f
private const val MESSAGE_WIDTH = 0.78f
private const val PREVIEW_KM_STEP = 500.0
private const val PREVIEW_TIME_STEP = 120_000.0
private val GHOST_LINE = listOf(0.75f, 0.65f, 0.61f, 0.51f, 0.44f, 0.29f)
