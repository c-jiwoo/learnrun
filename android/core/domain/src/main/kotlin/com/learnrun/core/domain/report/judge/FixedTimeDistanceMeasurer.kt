package com.learnrun.core.domain.report.judge

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.FixedTimeDistanceMeasurement
import com.learnrun.core.domain.model.run.Pause
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.TrackSegment
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.tracking.LocationFilter
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import java.time.Duration
import java.time.Instant

/** 이동 시간이 고정 시간에 처음 닿을 때의 실측 거리. 총 거리나 평균 페이스로 대체하지 않는다. */
data class FixedTimeDistanceRecord(
    val fixedDurationMs: Long,
    val distanceMeters: Double,
    val reachedAt: Instant,
) {
    fun toMeasurement(
        runId: Id,
        calculatedAt: Instant,
        ruleVersion: String,
    ) = FixedTimeDistanceMeasurement(runId, fixedDurationMs, distanceMeters, reachedAt, calculatedAt, ruleVersion)
}

/** 006 위치 필터의 누적 거리를 사용하고, 점 사이 시간·거리는 선형 보간한다(FR-042). */
class FixedTimeDistanceMeasurer(
    private val config: TrackingRuleConfig = TrackingRuleConfig.DEFAULT,
) {
    fun measure(
        startedAt: Instant,
        routePoints: List<RoutePoint>,
        pauses: List<Pause>,
        segments: List<TrackSegment>,
        fixedDurationMs: Long,
    ): FixedTimeDistanceRecord? {
        if (fixedDurationMs <= 0) return null
        val points = routePoints.sortedBy { it.seq }
        if (points.isEmpty()) return null
        val excluded =
            pauses.map { it.startedAt to it.endedAt } +
                segments.filter { it.kind in EXCLUDED }.map { it.startedAt to it.endedAt }
        val breaks = segments.filter { it.kind in BREAKS }.map { it.startedAt }
        val filter = LocationFilter(config)
        var previousAt = startedAt
        var countedAt: Instant? = null
        var movingMs = 0L
        var distance = 0.0
        for (point in points) {
            if (point.at.isBefore(startedAt)) continue
            if (breaks.any { !it.isBefore(previousAt) && it.isBefore(point.at) }) {
                filter.reset()
                countedAt = null
            }
            val outcome =
                filter.accept(
                    LocationFix(
                        Duration.between(startedAt, point.at).toNanos(),
                        point.latitude,
                        point.longitude,
                        point.altitudeMeters,
                        point.accuracyMeters,
                        null,
                    ),
                )
            // 채택하지 않은 점으로 거리를 보간하지 않는다. 다음 유효 점까지의 시간은 그대로 센다.
            if (!outcome.counted) continue
            val from = countedAt ?: previousAt
            val totalMs = Duration.between(from, point.at).toMillis()
            if (totalMs < 0) continue
            val boundaries =
                (
                    listOf(from, point.at) +
                        excluded
                            .flatMap { listOfNotNull(it.first, it.second) }
                            .filter { it.isAfter(from) && it.isBefore(point.at) }
                ).distinct().sorted()
            for ((a, b) in boundaries.zipWithNext()) {
                if (excluded.any { (start, end) -> !a.isBefore(start) && (end == null || a.isBefore(end)) }) continue
                val ms = Duration.between(a, b).toMillis()
                val delta = if (totalMs > 0) outcome.distanceMeters * ms / totalMs else 0.0
                if (movingMs + ms >= fixedDurationMs) {
                    val remaining = fixedDurationMs - movingMs
                    val meters = distance + if (ms > 0) delta * remaining / ms else 0.0
                    return FixedTimeDistanceRecord(fixedDurationMs, meters, a.plusMillis(remaining))
                }
                movingMs += ms
                distance += delta
            }
            countedAt = point.at
            previousAt = point.at
        }
        return null
    }

    private companion object {
        val EXCLUDED = setOf(TrackSegmentKind.STOPPED_EXCLUDED, TrackSegmentKind.APP_GAP)
        val BREAKS = setOf(TrackSegmentKind.SIGNAL_LOST, TrackSegmentKind.APP_GAP)
    }
}
