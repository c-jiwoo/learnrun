package com.learnrun.feature.report.charts

import com.learnrun.core.designsystem.chart.ChartRange
import com.learnrun.core.domain.report.chart.ChartData
import com.learnrun.core.domain.report.chart.Metric
import com.learnrun.core.domain.report.chart.Series

/** 데이터는 그대로 두고, 짧은 극단값에 눌린 페이스의 표시 축만 확대한다. null이면 전체 범위다. */
internal fun ChartData.paceViewport(series: Series): ChartRange? {
    if (series.metric != Metric.PACE && series.metric != Metric.GAP) return null
    val points = series.display.filter { it.value.isFinite() && it.value > 0 }.sortedBy { it.at }
    if (points.size < MIN_SAMPLES) return null
    val times = points.map { secondsAt(it.at) }
    if (times.last() - times.first() < MIN_DURATION_SECONDS) return null
    val breaks = interruptions(series)
    val weighted =
        points
            .mapIndexed { index, point ->
                val left = if (index == 0) times[index] else (times[index - 1] + times[index]) / 2
                val right = if (index == points.lastIndex) times[index] else (times[index] + times[index + 1]) / 2
                val excluded = breaks.sumOf { (minOf(right, it.end) - maxOf(left, it.start)).coerceAtLeast(0.0) }
                point.value to (right - left - excluded).coerceAtLeast(0.0)
            }.filter { it.second > 0 }
            .sortedBy { it.first }
    val total = weighted.sumOf { it.second }
    if (total <= 0) return null

    fun quantile(fraction: Double): Double {
        var elapsed = 0.0
        for ((value, duration) in weighted) {
            elapsed += duration
            if (elapsed >= total * fraction) return value
        }
        return weighted.last().first
    }
    val low = quantile(LOW_QUANTILE)
    val high = quantile(HIGH_QUANTILE)
    val span = maxOf(high - low, MIN_SPAN_SECONDS_PER_KM)
    if (points.minOf { it.value } >= low - span * EXTREME_SPANS && points.maxOf { it.value } <= high + span * EXTREME_SPANS) return null
    val center = (low + high) / 2
    val half = span * (0.5 + PADDING_RATIO)
    return ChartRange((center - half).coerceAtLeast(1.0), center + half)
}

private const val LOW_QUANTILE = 0.05
private const val HIGH_QUANTILE = 0.95
internal const val MIN_SPAN_SECONDS_PER_KM = 30.0
private const val PADDING_RATIO = 0.15
private const val EXTREME_SPANS = 2.0
private const val MIN_SAMPLES = 20
private const val MIN_DURATION_SECONDS = 30.0
