package com.learnrun.feature.tracking.ui.map

import com.learnrun.core.designsystem.component.RunMapPace
import com.learnrun.core.designsystem.route.LiveRouteCurrentMark
import com.learnrun.core.designsystem.route.LiveRouteKilometerMark
import com.learnrun.core.designsystem.route.LiveRouteMapData
import com.learnrun.core.designsystem.route.LiveRoutePiece
import com.learnrun.core.designsystem.route.LiveRouteSpan
import com.learnrun.core.designsystem.route.RouteCoordinate
import com.learnrun.core.designsystem.route.RouteMapData
import com.learnrun.core.domain.tracking.LiveRoute
import com.learnrun.core.domain.tracking.LiveRouteGap
import com.learnrun.core.domain.tracking.LiveRoutePoint
import com.learnrun.core.domain.tracking.PaceState

/**
 * 엔진이 낸 경로를 지도 표시 모델로 바꾼다(017 data-model 2절). 원본 점은 바꾸지 않는다.
 * 조각을 끊는 기준은 009 [RouteMapData.from]과 같다. 다만 017은 끊긴 구간을 어떤 선으로도 잇지 않는다(FR-003).
 */
internal object LiveRouteMapper {
    fun map(route: LiveRoute?): LiveRouteMapData {
        if (route == null) return LiveRouteMapData.EMPTY
        return LiveRouteMapData(
            pieces = pieces(route.points, route.gaps).map(::piece),
            kilometers = route.kilometers.map { LiveRouteKilometerMark(it.kilometer, it.point.coordinate(), it.paceSecPerKm) },
            current =
                route.current.point?.let { LiveRouteCurrentMark(it.coordinate(), it.accuracyMeters, route.current.headingDegrees) },
        )
    }

    // 이웃한 두 점 사이가 끊긴 구간에 걸치거나 시각 차가 10초를 넘으면 나눈다. 열린 구간은 끝이 없는 것으로 본다.
    private fun pieces(
        points: List<LiveRoutePoint>,
        gaps: List<LiveRouteGap>,
    ): List<List<LiveRoutePoint>> {
        if (points.isEmpty()) return emptyList()
        val result = mutableListOf<List<LiveRoutePoint>>()
        var current = mutableListOf(points.first())
        points.zipWithNext().forEach { (a, b) ->
            val cut =
                b.atEpochMs - a.atEpochMs > RouteMapData.MAX_POINT_GAP_MS ||
                    gaps.any { a.atEpochMs < (it.endEpochMs ?: Long.MAX_VALUE) && it.startEpochMs < b.atEpochMs }
            if (cut) {
                result += current
                current = mutableListOf()
            }
            current += b
        }
        result += current
        return result
    }

    // 두 점 사이 선은 도착한 점의 구간 색을 쓰고, 두 점이 모두 약한 점일 때만 점선이다.
    private fun piece(points: List<LiveRoutePoint>): LiveRoutePiece {
        val spans = mutableListOf<LiveRouteSpan>()
        points.zipWithNext().forEachIndexed { i, (a, b) ->
            val pace = paceOf(b)
            val dashed = a.weak && b.weak
            val last = spans.lastOrNull()
            if (last != null && last.pace == pace && last.dashed == dashed) {
                spans[spans.lastIndex] = last.copy(to = i + 1)
            } else {
                spans += LiveRouteSpan(i, i + 1, pace, dashed)
            }
        }
        return LiveRoutePiece(points.map { it.coordinate() }, spans)
    }

    // 007 인터벌 구간 표시가 페이스 상태보다 먼저다. 모르는 표시(AFTER 등)는 구간 색을 만들지 않고 페이스 상태를 본다.
    private fun paceOf(point: LiveRoutePoint): RunMapPace? {
        intervalPace(point.policyTag)?.let { return it }
        return when (point.paceState) {
            PaceState.IN_RANGE -> RunMapPace.IN_RANGE
            PaceState.FAST -> RunMapPace.FAST
            PaceState.SLOW -> RunMapPace.SLOW
            null -> null
        }
    }

    private fun intervalPace(tag: String?): RunMapPace? =
        when (tag?.substringBefore(':')) {
            "WARMUP", "COOLDOWN" -> RunMapPace.WARMUP
            "FAST" -> RunMapPace.INTERVAL_FAST
            "RECOVERY" -> RunMapPace.INTERVAL_EASY
            else -> null
        }

    private fun LiveRoutePoint.coordinate() = RouteCoordinate(latitude, longitude)
}
