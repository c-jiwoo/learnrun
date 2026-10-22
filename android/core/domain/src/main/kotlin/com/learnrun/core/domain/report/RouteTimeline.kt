package com.learnrun.core.domain.report

import com.learnrun.core.domain.model.run.Pause
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.TrackSegment
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.tracking.Geo
import java.time.Instant

/**
 * 저장된 경로 점과 `pauses`·`segments`로 점 사이 거리·이동 시간을 다시 만든다. 1분 창, 종료 GAP 확정, DEM 표본 추출이 같이 쓴다.
 *
 * - 시계를 멈추는 구간: `pauses`(자동·수동)와 `STOPPED_EXCLUDED`. 걸친 만큼 이동 시간에서 뺀다.
 * - 끊는 구간: `SIGNAL_LOST`·`APP_GAP`. 걸친 점 사이는 거리·시간을 모두 버린다(006처럼 끊긴 사이 거리를 메우지 않는다).
 * - `HEADWIND`는 그래프 띠로만 쓰고 여기서는 보지 않는다.
 */
class RouteTimeline private constructor(
    val points: List<RoutePoint>,
    private val stops: List<LongRange>,
    private val cuts: List<LongRange>,
    // 누적 이동 시간에서 빼는 구간. 멈춤에 APP_GAP을 더했다.
    private val clockStops: List<LongRange>,
) {
    val pairCount: Int get() = (points.size - 1).coerceAtLeast(0)

    fun startMs(pair: Int): Long = points[pair].at.toEpochMilli()

    fun endMs(pair: Int): Long = points[pair + 1].at.toEpochMilli()

    /** 점 [pair]와 다음 점 사이가 끊는 구간에 걸치면 true. */
    fun isCut(pair: Int): Boolean {
        val from = startMs(pair)
        val to = endMs(pair)
        return cuts.any { from < it.last && it.first < to }
    }

    /** 점 사이 이동 시간(ms). 끊긴 점 사이는 0이다. */
    fun movingMs(pair: Int): Long {
        if (isCut(pair)) return 0
        val from = startMs(pair)
        val to = endMs(pair)
        if (to <= from) return 0
        val stopped = stops.sumOf { (minOf(to, it.last) - maxOf(from, it.first)).coerceAtLeast(0) }
        return (to - from - stopped).coerceAtLeast(0)
    }

    /** 점 사이 haversine 거리(m). 끊긴 점 사이는 0, 멈춘 구간에 걸치면 이동 시간 비율만큼만 센다. */
    fun distanceMeters(pair: Int): Double {
        val from = startMs(pair)
        val to = endMs(pair)
        if (isCut(pair) || to <= from) return 0.0
        val a = points[pair]
        val b = points[pair + 1]
        return Geo.distanceMeters(a.latitude, a.longitude, b.latitude, b.longitude) * movingMs(pair) / (to - from)
    }

    /** 각 점까지의 누적 거리(m). 길이는 점 개수와 같고 첫 값은 0이다. */
    fun cumulativeDistances(): DoubleArray {
        val result = DoubleArray(points.size)
        for (pair in 0 until pairCount) result[pair + 1] = result[pair] + distanceMeters(pair)
        return result
    }

    /**
     * 각 점까지의 누적 이동 시간(ms). 006처럼 `SIGNAL_LOST` 동안은 시계가 흐르고 `APP_GAP`은 이동 시간에 넣지 않는다.
     * 1km `gapSplits`의 구간 이동 시간에 쓴다.
     */
    fun cumulativeMovingMs(): LongArray {
        val result = LongArray(points.size)
        for (pair in 0 until pairCount) {
            val from = startMs(pair)
            val to = endMs(pair)
            val stopped = clockStops.sumOf { (minOf(to, it.last) - maxOf(from, it.first)).coerceAtLeast(0) }
            result[pair + 1] = result[pair] + (to - from - stopped).coerceAtLeast(0)
        }
        return result
    }

    companion object {
        fun of(
            route: List<RoutePoint>,
            pauses: List<Pause>,
            segments: List<TrackSegment>,
        ): RouteTimeline {
            val points = route.sortedBy { it.seq }
            val openEnd = points.lastOrNull()?.at ?: Instant.EPOCH

            fun rangesOf(kind: TrackSegmentKind) = segments.filter { it.kind == kind }.map { range(it.startedAt, it.endedAt ?: openEnd) }
            val pauseRanges = pauses.map { range(it.startedAt, it.endedAt ?: openEnd) }
            val stopped = rangesOf(TrackSegmentKind.STOPPED_EXCLUDED)
            val appGaps = rangesOf(TrackSegmentKind.APP_GAP)
            return RouteTimeline(
                points = points,
                stops = merge(pauseRanges + stopped),
                cuts = rangesOf(TrackSegmentKind.SIGNAL_LOST) + appGaps,
                clockStops = merge(pauseRanges + stopped + appGaps),
            )
        }

        private fun range(
            from: Instant,
            to: Instant,
        ): LongRange = from.toEpochMilli()..maxOf(from, to).toEpochMilli()

        // 겹치는 멈춤 구간을 합쳐 두 번 빼지 않게 한다.
        private fun merge(ranges: List<LongRange>): List<LongRange> {
            val merged = mutableListOf<LongRange>()
            ranges.filter { it.last > it.first }.sortedBy { it.first }.forEach { range ->
                val last = merged.lastOrNull()
                if (last != null && range.first <= last.last) {
                    merged[merged.lastIndex] = last.first..maxOf(last.last, range.last)
                } else {
                    merged += range
                }
            }
            return merged
        }
    }
}
