package com.learnrun.feature.tracking.ui.map

import com.learnrun.core.designsystem.route.LiveRouteMapData
import com.learnrun.core.designsystem.route.LiveRouteSpan
import com.learnrun.core.designsystem.route.RouteCoordinate

/**
 * 카카오맵 경로 선 하나에 넣을 점 묶음(017 research 5절). [id]가 같고 내용이 같으면 이미 그린 선을 그대로 둔다.
 * [spans]의 인덱스는 이 묶음 안의 점 번호다.
 */
internal data class LiveRouteChunk(
    val id: String,
    val points: List<RouteCoordinate>,
    val spans: List<LiveRouteSpan>,
) {
    override fun toString(): String = "LiveRouteChunk($id, points=${points.size})"
}

/**
 * 이어진 조각을 [size]점씩 끊어 경로 선 여러 개로 나눈다. 이웃한 묶음은 경계 점 하나를 같이 써서 선이 이어진다.
 * 끊긴 구간(조각 사이)은 어떤 묶음도 같이 쓰지 않는다. 달리는 동안 점이 늘면 마지막 묶음만 바뀌므로
 * 2시간 달리기에서도 새 점마다 지도에 다시 넘기는 양이 [size]점을 넘지 않는다(SC-002).
 */
internal object LiveRouteChunks {
    const val SIZE = 500

    fun of(
        data: LiveRouteMapData,
        size: Int = SIZE,
    ): List<LiveRouteChunk> =
        data.pieces.flatMapIndexed { pieceIndex, piece ->
            if (piece.points.size < 2) return@flatMapIndexed emptyList()
            val last = piece.points.lastIndex
            (0 until last step size).mapIndexed { chunkIndex, from ->
                val to = minOf(from + size, last)
                val spans =
                    piece.spans
                        .filter { it.to > from && it.from < to }
                        .map { it.copy(from = maxOf(it.from, from) - from, to = minOf(it.to, to) - from) }
                LiveRouteChunk("$pieceIndex:$chunkIndex", piece.points.subList(from, to + 1).toList(), spans)
            }
        }
}
