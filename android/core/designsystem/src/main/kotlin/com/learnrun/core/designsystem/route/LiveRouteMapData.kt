package com.learnrun.core.designsystem.route

import androidx.compose.runtime.Immutable
import com.learnrun.core.designsystem.component.RunMapPace

/**
 * 달리는 중 지도에 그릴 실제 경로(017 data-model 2절). 카카오맵과 지도 배경 없는 대체 화면이 같은 값을 그린다.
 * SDK 타입은 넣지 않는다. 좌표가 로그·오류 메시지에 실리지 않게 [toString]에서 감춘다.
 *
 * @param pieces 끊기지 않고 이어진 조각들. 조각 사이(신호 불량·앱 공백·10초 넘는 틈)는 어떤 선으로도 잇지 않는다.
 * @param kilometers 끝난 1km 지점.
 * @param current 마지막 위치. 첫 위치 전이면 null이다.
 */
@Immutable
class LiveRouteMapData(
    val pieces: List<LiveRoutePiece>,
    val kilometers: List<LiveRouteKilometerMark>,
    val current: LiveRouteCurrentMark?,
) {
    val isEmpty: Boolean get() = pieces.isEmpty()

    val pointCount: Int get() = pieces.sumOf { it.points.size }

    /** 전체 맞춤용 경계. 점이 없으면 null이다. */
    val bounds: RouteBounds?
        get() {
            val all = pieces.flatMap { it.points }
            if (all.isEmpty()) return null
            return RouteBounds(
                south = all.minOf { it.latitude },
                west = all.minOf { it.longitude },
                north = all.maxOf { it.latitude },
                east = all.maxOf { it.longitude },
            )
        }

    override fun equals(other: Any?): Boolean =
        other is LiveRouteMapData && pieces == other.pieces && kilometers == other.kilometers && current == other.current

    override fun hashCode(): Int = (pieces.hashCode() * 31 + kilometers.hashCode()) * 31 + current.hashCode()

    override fun toString(): String = "LiveRouteMapData(pieces=${pieces.size}, points=$pointCount, kilometers=${kilometers.size})"

    companion object {
        val EMPTY = LiveRouteMapData(emptyList(), emptyList(), null)
    }
}

/**
 * 이어진 조각 하나. [spans]는 점 인덱스 범위로 나눈 선 모양이고 조각의 첫 점부터 마지막 점까지 빈틈없이 덮는다.
 * 이웃한 span은 경계 점 하나를 같이 쓴다.
 */
@Immutable
data class LiveRoutePiece(
    val points: List<RouteCoordinate>,
    val spans: List<LiveRouteSpan>,
) {
    override fun toString(): String = "LiveRoutePiece(points=${points.size}, spans=${spans.size})"
}

/**
 * [from]번째 점부터 [to]번째 점까지(둘 다 포함) 같은 모양으로 그리는 선.
 * [pace]가 null이면 기본 경로색이다(목표 페이스가 없거나 이어 달리기로 복원한 구간). [dashed]는 GPS가 약했던 구간이다.
 */
@Immutable
data class LiveRouteSpan(
    val from: Int,
    val to: Int,
    val pace: RunMapPace?,
    val dashed: Boolean,
)

/** 끝난 1km 지점. [paceSecPerKm]가 null이면 화면은 페이스 없이 표시한다. */
@Immutable
data class LiveRouteKilometerMark(
    val kilometer: Int,
    val at: RouteCoordinate,
    val paceSecPerKm: Double?,
) {
    override fun toString(): String = "LiveRouteKilometerMark($kilometer)"
}

/** 지금 위치. [headingDegrees]는 북쪽 0도·시계 방향이고 모르면 null이다. */
@Immutable
data class LiveRouteCurrentMark(
    val at: RouteCoordinate,
    val accuracyMeters: Double,
    val headingDegrees: Double?,
) {
    override fun toString(): String = "LiveRouteCurrentMark(hidden)"
}
