package com.learnrun.feature.report.charts

import com.learnrun.core.designsystem.chart.ChartRange
import com.learnrun.core.domain.report.chart.Metric
import kotlin.math.ceil
import kotlin.math.floor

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

/**
 * 페이스·GAP 축 끝을 바깥쪽 눈금 단위로 맞춘다(009 FR-025). 축 글자는 위·가운데·아래 셋이라
 * 폭을 단위의 짝수 배로 맞춰 가운데 글자도 단위에 떨어지게 한다. 폭이 3분/km 이하이면 30초, 넘으면 1분 단위다.
 * 다른 지표는 그대로 돌려준다.
 */
internal fun Metric.roundedAxisRange(range: ChartRange): ChartRange {
    if (this != Metric.PACE && this != Metric.GAP) return range
    val step = if (range.max - range.min <= PACE_FINE_SPAN_SECONDS) PACE_FINE_STEP_SECONDS else PACE_COARSE_STEP_SECONDS
    val low = (floor(range.min / step) * step).coerceAtLeast(step)
    var high = ceil(range.max / step) * step
    if (high <= low) high = low + step
    if (((high - low) / step).toLong() % 2 == 1L) high += step
    return ChartRange(low, high)
}

private const val PACE_FINE_STEP_SECONDS = 30.0
private const val PACE_COARSE_STEP_SECONDS = 60.0
private const val PACE_FINE_SPAN_SECONDS = 180.0
