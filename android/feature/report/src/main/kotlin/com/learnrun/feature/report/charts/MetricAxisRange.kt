package com.learnrun.feature.report.charts

import com.learnrun.core.designsystem.chart.ChartRange
import com.learnrun.core.domain.report.chart.Metric

/**
 * 자동 y축 범위(009 FR-025). 값 폭이 지표별 최소 폭보다 좁으면 가운데를 기준으로 최소 폭까지 넓힌다.
 * 축 글자는 페이스를 초, 나머지를 정수로 반올림하므로 폭이 좁으면 위·가운데·아래 글자가 같아진다.
 * 값이 없으면 null이다.
 */
internal fun Metric.autoAxisRange(values: List<Double>): ChartRange? {
    val finite = values.filter { it.isFinite() }
    if (finite.isEmpty()) return null
    val min = finite.min()
    val max = finite.max()
    val span = minAxisSpan()
    if (max - min >= span) return ChartRange(min, max)
    val center = (min + max) / 2
    val low = center - span / 2
    // 고도만 음수가 될 수 있다. 다른 지표는 0 아래 축 글자를 만들지 않는다.
    if (this != Metric.ELEVATION && low < 0) return ChartRange(0.0, maxOf(max, span))
    return ChartRange(low, low + span)
}

/** 축 최소 폭. 페이스·GAP은 확대 축([paceViewport])과 같은 30초/km, 나머지는 10(spm·m·bpm)이다. */
internal fun Metric.minAxisSpan(): Double =
    when (this) {
        Metric.PACE, Metric.GAP -> MIN_SPAN_SECONDS_PER_KM
        Metric.CADENCE, Metric.ELEVATION, Metric.HEART_RATE -> MIN_SPAN_OTHER
    }

private const val MIN_SPAN_OTHER = 10.0
