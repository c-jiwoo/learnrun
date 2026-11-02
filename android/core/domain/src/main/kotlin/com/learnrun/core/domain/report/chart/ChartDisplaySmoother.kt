package com.learnrun.core.domain.report.chart

import kotlin.math.exp

/** 표시선만 보정한다. 원본 지표·표본 시각·커서 조회 값은 바꾸지 않는다. */
object ChartDisplaySmoother {
    const val RADIUS_MS = 15_000L
    const val SIGMA_MS = 5_000.0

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
        return targets.map { target ->
            val chunk = chunks.firstOrNull { target.at >= it.first().at && target.at <= it.last().at }
            if (chunk == null || chunk.size < 3) target else smoothAt(chunk, target)
        }
    }

    private fun smoothAt(
        points: List<ChartPoint>,
        target: ChartPoint,
    ): ChartPoint {
        val center = target.at.toEpochMilli()
        var low = 0
        var high = points.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (points[mid].at.toEpochMilli() < center - RADIUS_MS) low = mid + 1 else high = mid
        }
        var weighted = 0.0
        var total = 0.0
        var min = Double.POSITIVE_INFINITY
        var max = Double.NEGATIVE_INFINITY
        var index = low
        while (index < points.size) {
            val point = points[index]
            val at = point.at.toEpochMilli()
            if (at > center + RADIUS_MS) break
            val before = points.getOrNull(index - 1)?.let { at - it.at.toEpochMilli() }
            val after = points.getOrNull(index + 1)?.let { it.at.toEpochMilli() - at }
            // 각 표본이 차지하는 시간으로 가중해 밀집한 구간에 평균이 치우치지 않게 한다.
            val span = ((before ?: after ?: 1L) + (after ?: before ?: 1L)) / 2.0
            val distance = (at - center) / SIGMA_MS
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
