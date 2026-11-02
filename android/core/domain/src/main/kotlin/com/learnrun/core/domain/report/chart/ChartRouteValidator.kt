package com.learnrun.core.domain.report.chart

import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.TrackSegment
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.tracking.LocationFilter
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import java.time.Duration

/** 저장값은 건드리지 않고 그래프 계산용 경로만 실시간 위치 필터로 다시 선별한다. */
internal object ChartRouteValidator {
    fun validate(
        tracking: Tracking,
        config: TrackingRuleConfig,
    ): Tracking {
        val points = tracking.routePoints.sortedBy { it.seq }
        val origin = points.firstOrNull()?.at ?: return tracking
        val end = tracking.endedAt ?: points.last().at
        val stops =
            tracking.pauses.map { TimeRange(it.startedAt, it.endedAt ?: end) } +
                tracking.segments.filter { it.kind == TrackSegmentKind.STOPPED_EXCLUDED }.map { TimeRange(it.startedAt, it.endedAt ?: end) }
        val interruptions =
            stops +
                tracking.segments
                    .filter { it.kind == TrackSegmentKind.SIGNAL_LOST || it.kind == TrackSegmentKind.APP_GAP }
                    .map { TimeRange(it.startedAt, it.endedAt ?: end) }
        val boundaries = interruptions.flatMap { listOf(it.start, it.end) }.distinct().sorted()
        val filter = LocationFilter(config)
        val accepted = mutableListOf<RoutePoint>()
        var previous: RoutePoint? = null
        points.forEach { point ->
            // 저장된 wall 시각이 역행한 점도 실시간의 단조 시각 검사처럼 제외한다.
            val last = previous
            if (last != null && point.at <= last.at) return@forEach
            val nanos = Duration.between(origin, point.at).toNanos()
            if (last == null || boundaries.any { it > last.at && it <= point.at }) filter.begin(nanos)
            filter.tick(nanos)
            val outcome =
                filter.accept(
                    LocationFix(nanos, point.latitude, point.longitude, point.altitudeMeters, point.accuracyMeters, null),
                    stopped = stops.any { point.at >= it.start && point.at < it.end },
                )
            previous = point
            if (outcome.counted) accepted += point
        }
        // 긴 관측 공백이나 정지·신호 경계를 가로지른 두 점 사이의 이동은 추측하지 않는다.
        val unknown =
            accepted.zipWithNext().filter { (a, b) ->
                Duration.between(a.at, b.at).toMillis() > ChartSeriesBuilder.SAMPLE_GAP_MS ||
                    boundaries.any { it > a.at && it < b.at }
            }
        val nextSeq = (tracking.segments.maxOfOrNull { it.seq } ?: -1) + 1
        val cuts =
            unknown.mapIndexed { index, (a, b) ->
                TrackSegment(nextSeq + index, TrackSegmentKind.SIGNAL_LOST, a.at, b.at, null, null, false)
            }
        return tracking.copy(routePoints = accepted, segments = tracking.segments + cuts)
    }
}
