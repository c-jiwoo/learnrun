package com.learnrun.core.designsystem.route

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier

/**
 * 경로 지도 렌더러(009 research 5절). 결과 화면과 011 상세는 이 인터페이스만 안다.
 * 구현은 지도 배경 없는 [RouteCanvas]와 카카오맵 위에 그리는 `KakaoRouteMap`(feature/report) 두 개다.
 * 경로 좌표는 화면 안에서만 쓰고 서버·로그로 보내지 않는다.
 */
interface RouteMapRenderer {
    @Composable
    fun Render(
        route: RouteMapData,
        modifier: Modifier,
    )
}

/** 지도 배경 없이 그리는 기본 렌더러. 키가 없거나 SDK를 못 쓰는 환경(테스트·에뮬레이터)에서 쓴다. */
object RouteCanvasRenderer : RouteMapRenderer {
    @Composable
    override fun Render(
        route: RouteMapData,
        modifier: Modifier,
    ) = RouteCanvas(route = route, modifier = modifier)
}

/** 경로 점 하나. [atEpochMs]는 끊긴 구간을 나누는 데만 쓴다. */
data class RouteSample(
    val latitude: Double,
    val longitude: Double,
    val atEpochMs: Long,
) {
    override fun toString(): String = "RouteSample(hidden)"
}

/** 화면에 그릴 좌표. 로그·오류 메시지에 좌표가 실리지 않게 [toString]을 감춘다. */
@Immutable
data class RouteCoordinate(
    val latitude: Double,
    val longitude: Double,
) {
    override fun toString(): String = "RouteCoordinate(hidden)"
}

/** 끊긴 구간. 앞 조각의 마지막 점 [from]과 다음 조각의 첫 점 [to]를 점선으로 잇는다. */
@Immutable
data class RouteBreak(
    val from: RouteCoordinate,
    val to: RouteCoordinate,
) {
    override fun toString(): String = "RouteBreak(hidden)"
}

/** 경로 경계 상자. 카메라 맞춤과 [RouteCanvas] 투영에 쓴다. */
@Immutable
data class RouteBounds(
    val south: Double,
    val west: Double,
    val north: Double,
    val east: Double,
) {
    override fun toString(): String = "RouteBounds(hidden)"
}

/**
 * 그릴 경로. [pieces]는 끊기지 않고 이어진 점 묶음이고 [breaks]는 그 사이 끊긴 구간이다.
 * 점이 없으면 [isEmpty]이고 화면은 "경로 없음"을 보인다.
 */
@Immutable
class RouteMapData private constructor(
    val pieces: List<List<RouteCoordinate>>,
    val breaks: List<RouteBreak>,
    val sections: List<RouteSection> = emptyList(),
) {
    val isEmpty: Boolean get() = pieces.isEmpty()

    val start: RouteCoordinate? get() = pieces.firstOrNull()?.firstOrNull()

    val end: RouteCoordinate? get() = pieces.lastOrNull()?.lastOrNull()

    val pointCount: Int get() = pieces.sumOf { it.size }

    val bounds: RouteBounds?
        get() {
            val all = pieces.flatten()
            if (all.isEmpty()) return null
            return RouteBounds(
                south = all.minOf { it.latitude },
                west = all.minOf { it.longitude },
                north = all.maxOf { it.latitude },
                east = all.maxOf { it.longitude },
            )
        }

    override fun equals(other: Any?): Boolean =
        other is RouteMapData && pieces == other.pieces && breaks == other.breaks && sections == other.sections

    override fun hashCode(): Int = (31 * pieces.hashCode() + breaks.hashCode()) * 31 + sections.hashCode()

    // 점 개수만 남긴다. 좌표는 넣지 않는다.
    override fun toString(): String =
        "RouteMapData(pieces=${pieces.size}, points=$pointCount, breaks=${breaks.size}, sections=${sections.size})"

    companion object {
        /** 연속 점 시각 차가 이 값을 넘으면 끊긴 구간으로 본다(009 T042). */
        const val MAX_POINT_GAP_MS: Long = 10_000

        val EMPTY: RouteMapData = RouteMapData(emptyList(), emptyList())

        /**
         * 경로 점을 시각 순으로 이어 조각으로 나눈다. 연속 점 사이가 [signalLost] 구간(epoch ms)에 걸치거나
         * 시각 차가 [maxGapMs]를 넘으면 그 사이를 끊는다.
         */
        fun from(
            samples: List<RouteSample>,
            signalLost: List<LongRange> = emptyList(),
            maxGapMs: Long = MAX_POINT_GAP_MS,
            toneAt: ((atEpochMs: Long) -> RoutePaceTone)? = null,
        ): RouteMapData {
            if (samples.isEmpty()) return EMPTY
            val ordered = samples.sortedBy { it.atEpochMs }
            val pieces = mutableListOf<List<RouteCoordinate>>()
            var current = mutableListOf(ordered.first().coordinate())
            // [toneAt]이 있으면 선분마다 끝점 시각의 상태로 색을 정하고, 상태가 바뀌는 점에서 선을 나눈다. 이웃 선은 경계 점을 같이 쓴다.
            val sections = mutableListOf<RouteSection>()
            var section = mutableListOf(ordered.first().coordinate())
            var tone: RoutePaceTone? = null
            ordered.zipWithNext().forEach { (a, b) ->
                val cut = b.atEpochMs - a.atEpochMs > maxGapMs || signalLost.any { a.atEpochMs < it.last && it.first < b.atEpochMs }
                if (cut) {
                    pieces += current
                    current = mutableListOf()
                    if (section.size >= 2) sections += RouteSection(section, tone ?: RoutePaceTone.NONE)
                    section = mutableListOf(b.coordinate())
                    tone = null
                } else if (toneAt != null) {
                    val next = toneAt(b.atEpochMs)
                    val previous = tone
                    if (previous != null && next != previous) {
                        sections += RouteSection(section, previous)
                        section = mutableListOf(a.coordinate())
                    }
                    tone = next
                    section += b.coordinate()
                }
                current += b.coordinate()
            }
            pieces += current
            if (toneAt != null && section.size >= 2) sections += RouteSection(section, tone ?: RoutePaceTone.NONE)
            val breaks = pieces.zipWithNext().map { (before, after) -> RouteBreak(before.last(), after.first()) }
            // 모든 선이 기본 색이면 구간 색이 없는 경로와 같게 둔다.
            val colored = sections.takeIf { list -> list.any { it.tone != RoutePaceTone.NONE } }.orEmpty()
            return RouteMapData(pieces, breaks, colored)
        }

        private fun RouteSample.coordinate() = RouteCoordinate(latitude, longitude)
    }
}

/** 그 자리 페이스가 목표 범위에 비해 어땠는지(판정 기준). 판정에서 뺀 출발 구간·목표 범위 없음은 [NONE]이고 기본 경로 색으로 그린다. */
enum class RoutePaceTone {
    SLOW,
    IN_RANGE,
    FAST,
    NONE,
}

/** 한 가지 페이스 색으로 그릴 선. 끊긴 구간을 넘지 않는다. */
@Immutable
data class RouteSection(
    val points: List<RouteCoordinate>,
    val tone: RoutePaceTone,
) {
    override fun toString(): String = "RouteSection(points=${points.size}, tone=$tone)"
}
