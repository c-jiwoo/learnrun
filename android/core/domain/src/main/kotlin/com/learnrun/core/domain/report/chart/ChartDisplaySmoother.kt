package com.learnrun.core.domain.report.chart

import kotlin.math.exp

/** 표시선만 보정한다. 원본 지표·표본 시각·커서 조회 값은 바꾸지 않는다. */
object ChartDisplaySmoother {
    const val RADIUS_MS = 15_000L
    const val SIGMA_MS = 5_000.0

    // 페이스·GAP은 5초 거리로 계산해 GPS 흔들림이 1분 안쪽 주기로 남는다. 분 단위 흐름은 살리고 그보다 짧은 흔들림만 걷어 낸다(009 FR-025).
    const val PACE_RADIUS_MS = 45_000L
    const val PACE_SIGMA_MS = 15_000.0

    fun smooth(
        series: Series,
        breaks: List<TimeRange>,
    ): List<ChartPoint> {
        val targets = series.display.filter { it.value.isFinite() && !breaks.covers(it.at) }
        val source =
            series.raw
                .filter { it.value.isFinite() && !breaks.covers(it.at) }
                .sortedBy { it.at }
                .distinctBy { it.at }
        if (source.isEmpty()) return targets
        val chunks = mutableListOf<MutableList<ChartPoint>>(mutableListOf(source.first()))
        source.zipWithNext().forEach { (a, b) ->
            if (breaks.any { it.start < b.at && it.end > a.at }) chunks += mutableListOf<ChartPoint>()
            chunks.last() += b
        }
        val pace = series.metric == Metric.PACE || series.metric == Metric.GAP
        val radiusMs = if (pace) PACE_RADIUS_MS else RADIUS_MS
        val sigmaMs = if (pace) PACE_SIGMA_MS else SIGMA_MS
        return targets.map { target ->
            val chunk = chunks.firstOrNull { target.at >= it.first().at && target.at <= it.last().at }
            if (chunk == null || chunk.size < 3) target else smoothAt(chunk, target, radiusMs, sigmaMs)
        }
    }

    private fun smoothAt(
        points: List<ChartPoint>,
        target: ChartPoint,
        radiusMs: Long,
        sigmaMs: Double,
    ): ChartPoint {
        val center = target.at.toEpochMilli()
        var low = 0
        var high = points.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (points[mid].at.toEpochMilli() < center - radiusMs) low = mid + 1 else high = mid
        }
        var weighted = 0.0
        var total = 0.0
        var min = Double.POSITIVE_INFINITY
        var max = Double.NEGATIVE_INFINITY
        var index = low
        while (index < points.size) {
            val point = points[index]
            val at = point.at.toEpochMilli()
            if (at > center + radiusMs) break
            val before = points.getOrNull(index - 1)?.let { at - it.at.toEpochMilli() }
            val after = points.getOrNull(index + 1)?.let { it.at.toEpochMilli() - at }
            // 각 표본이 차지하는 시간으로 가중해 밀집한 구간에 평균이 치우치지 않게 한다.
            val span = ((before ?: after ?: 1L) + (after ?: before ?: 1L)) / 2.0
            val distance = (at - center) / sigmaMs
            val weight = exp(-0.5 * distance * distance) * span.coerceAtLeast(1.0)
            weighted += point.value * weight
            total += weight
            min = minOf(min, point.value)
            max = maxOf(max, point.value)
            index += 1
        }
        return if (total > 0) ChartPoint(target.at, (weighted / total).coerceIn(min, max)) else target
    }
}
