package com.learnrun.feature.records.growth

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.records.GrowthBodySignals
import com.learnrun.core.domain.records.GrowthMonthlyBody
import com.learnrun.feature.records.R
import java.time.YearMonth
import kotlin.math.max
import kotlin.math.roundToInt

/** 평균 페이스 카드. 최근 달들의 월 평균 페이스를 선 그래프로 그리고, 빠를수록 위로 간다. 값이 있는 달이 없으면 카드를 그리지 않는다. */
@Composable
internal fun GrowthPaceCard(
    signals: GrowthBodySignals,
    modifier: Modifier = Modifier,
) {
    bodySignal(BodyKind.PACE, signals)?.let { BodySignalCard(it, modifier) }
}

/** 케이던스 카드. 최근 달들의 월 평균 케이던스를 선 그래프로 그린다. 값이 있는 달이 없으면 카드를 그리지 않는다. */
@Composable
internal fun GrowthCadenceCard(
    signals: GrowthBodySignals,
    modifier: Modifier = Modifier,
) {
    bodySignal(BodyKind.CADENCE, signals)?.let { BodySignalCard(it, modifier) }
}

/** 지표 하나. [months]는 값이 있는 달만 오래된 순으로 담고, [first]·[latest]는 그래프 설명에 쓰는 처음 달·이번 달 값이다. */
private data class BodySignal(
    val kind: BodyKind,
    val months: List<Pair<YearMonth, Double>>,
    val first: Pair<YearMonth, Double>,
    val latest: Pair<YearMonth, Double>,
)

private enum class BodyKind(
    val minSpan: Double,
) {
    // 초/km. 빠를수록(작을수록) 위다.
    PACE(minSpan = 60.0),

    // 분당 걸음. 많을수록 위다.
    CADENCE(minSpan = 12.0),
    ;

    fun value(body: GrowthMonthlyBody): Double? = if (this == PACE) body.paceSecPerKm else body.cadenceSpm

    /** 클수록 좋은 쪽으로 바꾼 값. 그래프 높이를 그대로 정한다. */
    fun score(value: Double): Double = if (this == PACE) -value else value
}

private fun bodySignal(
    kind: BodyKind,
    signals: GrowthBodySignals,
): BodySignal? {
    val months = signals.months.mapNotNull { body -> kind.value(body)?.let { body.month to it } }
    if (months.isEmpty()) return null
    val first = kind.value(signals.first)?.let { signals.first.month to it } ?: months.first()
    val latest = kind.value(signals.latest)?.let { signals.latest.month to it } ?: months.last()
    return BodySignal(kind, months, first, latest)
}

@Composable
private fun BodySignalCard(
    signal: BodySignal,
    modifier: Modifier = Modifier,
) {
    val name =
        stringResource(if (signal.kind == BodyKind.PACE) R.string.growth_body_pace_name else R.string.growth_body_cadence_name)
    val description =
        stringResource(
            R.string.growth_body_track_description,
            name,
            monthText(signal.first.first),
            valueText(signal.kind, signal.first.second),
            monthText(signal.latest.first),
            valueText(signal.kind, signal.latest.second),
        )
    LearnRunCard(
        modifier.fillMaxWidth().testTag("growth_body_${signal.kind.name.lowercase()}"),
        verticalArrangement = growthCardArrangement(),
    ) {
        GrowthCardHeader(name)
        MonthlyLineChart(signal, Modifier.fillMaxWidth().semantics { contentDescription = description })
    }
}

@Composable
private fun monthText(month: YearMonth): String = stringResource(R.string.growth_month, month.monthValue)

private fun valueText(
    kind: BodyKind,
    value: Double,
): String = if (kind == BodyKind.PACE) paceMark(value) else value.roundToInt().toString()

/** 각 달의 높이(0~1, 1이 위). 차이가 작아도 선이 들쭉날쭉해 보이지 않게 [BodyKind.minSpan]만큼은 범위를 둔다. */
private fun BodySignal.heights(): List<Float> {
    val scores = months.map { kind.score(it.second) }
    val low = scores.min()
    val high = scores.max()
    val span = max(high - low, kind.minSpan)
    val start = (low + high) / 2 - span / 2
    return scores.map { ((it - start) / span).toFloat() }
}

/**
 * 달마다 점 하나인 선 그래프. 점은 가로로 고르게 두고, 점 위에 값, 맨 밑에 달을 쓴다. 지난 달은 빈 점, 이번 달은 큰 채운 점이다.
 * 양 끝 글은 그래프 안쪽으로 밀어 잘리지 않게 한다.
 */
@Composable
private fun MonthlyLineChart(
    signal: BodySignal,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val typography = LearnRunTheme.typography
    val sizes = LearnRunTheme.sizes
    val spacing = LearnRunTheme.spacing
    val measurer = rememberTextMeasurer()
    val lastIndex = signal.months.lastIndex
    val valueLabels =
        signal.months.mapIndexed { index, (_, value) ->
            val color = if (index == lastIndex) colors.primaryText else colors.textSecondary
            measurer.measure(valueText(signal.kind, value), typography.numberSmall.merge(TextStyle(color = color)))
        }
    val monthLabels =
        signal.months.map { (month, _) ->
            measurer.measure(monthText(month), typography.micro.merge(TextStyle(color = colors.textSecondary)))
        }
    val heights = signal.heights()
    val density = LocalDensity.current
    val geometry =
        with(density) {
            ChartGeometry(
                inset = spacing.lg.toPx(),
                gap = spacing.xxs.toPx(),
                pointRadius = sizes.chartMarker.toPx() / 2,
                latestRadius = sizes.chartMarker.toPx() / 2 + sizes.chartStroke.toPx(),
                valueHeight = valueLabels.maxOf { it.size.height }.toFloat(),
                plotSpan = (spacing.xxl * 2).toPx(),
                areaDepth = spacing.md.toPx(),
                monthHeight = monthLabels.maxOf { it.size.height }.toFloat(),
            )
        }
    val line = colors.primary.end
    val surface = colors.surface
    Canvas(modifier.height(with(density) { geometry.height.toDp() })) {
        val points =
            heights.mapIndexed { index, height ->
                val x =
                    if (lastIndex == 0) {
                        size.width / 2
                    } else {
                        geometry.inset + (size.width - geometry.inset * 2) * index / lastIndex
                    }
                Offset(x, geometry.plotTop + geometry.plotSpan * (1 - height))
            }
        val path = Path().apply { points.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) } }
        val area =
            Path().apply {
                addPath(path)
                lineTo(points.last().x, geometry.baseline)
                lineTo(points.first().x, geometry.baseline)
                close()
            }
        drawPath(
            area,
            Brush.verticalGradient(
                listOf(line.copy(alpha = AREA_ALPHA), Color.Transparent),
                startY = geometry.plotTop,
                endY = geometry.baseline,
            ),
        )
        drawPath(path, line, style = Stroke(sizes.chartGapStroke.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        points.forEachIndexed { index, point ->
            val latest = index == lastIndex
            val radius = if (latest) geometry.latestRadius else geometry.pointRadius
            if (latest) {
                drawCircle(line, radius, point)
            } else {
                drawCircle(surface, radius, point)
                drawCircle(line, radius, point, style = Stroke(sizes.chartStroke.toPx()))
            }
            val value = valueLabels[index]
            drawLabel(value, point.x, point.y - radius - geometry.gap - value.size.height)
            drawLabel(monthLabels[index], point.x, geometry.monthTop)
        }
    }
}

/** 점 [centerX]에 가운데를 맞추되 그래프 양 끝을 넘지 않게 민다. */
private fun DrawScope.drawLabel(
    label: TextLayoutResult,
    centerX: Float,
    top: Float,
) {
    val width = label.size.width.toFloat()
    val left = (centerX - width / 2).coerceIn(0f, max(0f, size.width - width))
    drawText(label, topLeft = Offset(left, top))
}

/** 그래프 세로 배치(px). 맨 위 값 글 → 점이 오가는 범위 [plotSpan] → 채움 밑변 → 달 글 순서다. */
private data class ChartGeometry(
    val inset: Float,
    val gap: Float,
    val pointRadius: Float,
    val latestRadius: Float,
    val valueHeight: Float,
    val plotSpan: Float,
    val areaDepth: Float,
    val monthHeight: Float,
) {
    val plotTop: Float get() = valueHeight + gap + latestRadius
    val baseline: Float get() = plotTop + plotSpan + areaDepth
    val monthTop: Float get() = baseline + gap
    val height: Float get() = monthTop + monthHeight
}

// 선 밑 채움의 맨 위 투명도. 아래로 갈수록 투명해진다.
private const val AREA_ALPHA = 0.2f

@Preview(name = "평균 페이스 · 케이던스 · 세 달", widthDp = 390)
@Composable
private fun GrowthBodyCardsImprovedPreview() {
    BodyCardsPreview(
        previewSignals(
            GrowthMonthlyBody(YearMonth.of(2026, 9), paceSecPerKm = 497.0, cadenceSpm = 148.0),
            GrowthMonthlyBody(YearMonth.of(2026, 10), paceSecPerKm = 448.0, cadenceSpm = 152.0),
            GrowthMonthlyBody(YearMonth.of(2026, 11), paceSecPerKm = 402.0, cadenceSpm = 157.0),
        ),
    )
}

@Preview(name = "평균 페이스 · 케이던스 · 6개월", widthDp = 390)
@Composable
private fun GrowthBodyCardsSixMonthsPreview() {
    BodyCardsPreview(
        previewSignals(
            GrowthMonthlyBody(YearMonth.of(2026, 6), paceSecPerKm = 512.0, cadenceSpm = 146.0),
            GrowthMonthlyBody(YearMonth.of(2026, 7), paceSecPerKm = 497.0, cadenceSpm = 149.0),
            GrowthMonthlyBody(YearMonth.of(2026, 8), paceSecPerKm = 505.0, cadenceSpm = 148.0),
            GrowthMonthlyBody(YearMonth.of(2026, 9), paceSecPerKm = 471.0, cadenceSpm = 153.0),
            GrowthMonthlyBody(YearMonth.of(2026, 10), paceSecPerKm = 448.0, cadenceSpm = 155.0),
            GrowthMonthlyBody(YearMonth.of(2026, 11), paceSecPerKm = 431.0, cadenceSpm = 158.0),
        ),
    )
}

@Preview(name = "평균 페이스만 · 두 달, 느려짐, 케이던스 없음", widthDp = 390)
@Composable
private fun GrowthBodyCardsPaceOnlyPreview() {
    BodyCardsPreview(
        previewSignals(
            GrowthMonthlyBody(YearMonth.of(2026, 10), paceSecPerKm = 410.0, cadenceSpm = null),
            GrowthMonthlyBody(YearMonth.of(2026, 11), paceSecPerKm = 422.0, cadenceSpm = null),
        ),
    )
}

/** 화면처럼 두 카드를 위아래로 둔다. 값이 없는 카드는 그리지 않는다. */
@Composable
private fun BodyCardsPreview(signals: GrowthBodySignals) {
    GrowthCardPreview {
        Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md)) {
            GrowthPaceCard(signals)
            GrowthCadenceCard(signals)
        }
    }
}

private fun previewSignals(vararg months: GrowthMonthlyBody): GrowthBodySignals =
    GrowthBodySignals(first = months.first(), latest = months.last(), months = months.toList())

/** 카드 미리보기 틀. 화면 바탕 위에 화면 여백을 두고 카드를 놓는다. */
@Composable
internal fun GrowthCardPreview(content: @Composable () -> Unit) {
    LearnRunTheme {
        Box(Modifier.background(LearnRunTheme.colors.screen).padding(LearnRunTheme.spacing.screenHorizontal)) { content() }
    }
}
