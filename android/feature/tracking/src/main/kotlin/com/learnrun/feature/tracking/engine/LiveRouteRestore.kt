package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.tracking.LiveRouteKilometer
import com.learnrun.core.domain.tracking.LiveRoutePoint
import com.learnrun.core.domain.tracking.LocationFilter
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import java.time.Duration

/**
 * 이어 달리기 때 중간 저장한 기록으로 지도 경로를 다시 만든다(017 data-model 5절). 새로 저장하는 값은 없다.
 * 저장 점에는 그때의 페이스 상태·정책 구간이 없어 null로 두고, 1km 지점은 위치 필터를 다시 돌려 찾는다.
 */
internal object LiveRouteRestore {
    fun points(
        routePoints: List<RoutePoint>,
        config: TrackingRuleConfig,
    ): List<LiveRoutePoint> =
        routePoints.map { point ->
            LiveRoutePoint(
                latitude = point.latitude,
                longitude = point.longitude,
                accuracyMeters = point.accuracyMeters,
                atEpochMs = point.at.toEpochMilli(),
                paceState = null,
                policyTag = null,
                weak = point.accuracyMeters > config.maxAccuracyMeters,
            )
        }

    /**
     * 저장한 1km 구간마다 그 거리를 처음 넘긴 점을 찾는다. 일시정지 안의 점은 엔진처럼 거리에 넣지 않는다.
     * 다시 돌린 거리가 저장 거리보다 짧아 지점을 못 찾으면 그 km 표시는 만들지 않는다.
     */
    fun kilometers(
        tracking: Tracking,
        points: List<LiveRoutePoint>,
        config: TrackingRuleConfig,
    ): List<LiveRouteKilometer> {
        val route = tracking.routePoints
        val first = route.firstOrNull() ?: return emptyList()
        val splits = tracking.splits.sortedBy { it.index }
        if (splits.isEmpty()) return emptyList()
        val filter = LocationFilter(config)
        val found = mutableListOf<LiveRouteKilometer>()
        var distance = 0.0
        route.forEachIndexed { i, point ->
            val nanos = Duration.between(first.at, point.at).toNanos()
            val outcome =
                filter.accept(LocationFix(nanos, point.latitude, point.longitude, point.altitudeMeters, point.accuracyMeters, null))
            val paused = tracking.pauses.any { !point.at.isBefore(it.startedAt) && (it.endedAt == null || point.at.isBefore(it.endedAt)) }
            if (!outcome.counted || paused) return@forEachIndexed
            distance += outcome.distanceMeters
            while (found.size < splits.size && distance >= (found.size + 1) * KILOMETER) {
                val split = splits[found.size]
                found += LiveRouteKilometer(split.index + 1, points[i], split.paceSecPerKm)
            }
        }
        return found
    }

    private const val KILOMETER = 1_000.0
}
