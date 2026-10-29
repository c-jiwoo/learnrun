package com.learnrun.feature.tracking.ui.map

import com.learnrun.core.designsystem.component.RunMapPace
import com.learnrun.core.designsystem.route.LiveRouteMapData
import com.learnrun.core.designsystem.route.LiveRoutePiece
import com.learnrun.core.designsystem.route.LiveRouteSpan
import com.learnrun.core.designsystem.route.RouteCoordinate
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// 017 T030: 카카오맵 경로 선은 500점 묶음으로 나눠, 점이 늘어도 마지막 묶음만 다시 그린다(research 5절, SC-002).
class LiveRouteChunksTest {
    private fun coords(
        n: Int,
        from: Int = 0,
    ) = (from until from + n).map { RouteCoordinate(37.5 + it * 1e-5, 127.0) }

    private fun data(vararg pieces: LiveRoutePiece) = LiveRouteMapData(pieces.toList(), emptyList(), null)

    private fun plain(points: List<RouteCoordinate>) =
        LiveRoutePiece(points, listOf(LiveRouteSpan(0, points.lastIndex, RunMapPace.IN_RANGE, false)))

    @Test
    fun `500점마다 나누고 이웃한 묶음은 경계 점 하나를 같이 쓴다`() {
        val points = coords(1_200)

        val chunks = LiveRouteChunks.of(data(plain(points)))

        assertEquals(listOf(501, 501, 200), chunks.map { it.points.size })
        assertEquals(chunks[0].points.last(), chunks[1].points.first())
        assertEquals(chunks[1].points.last(), chunks[2].points.first())
        assertEquals(points.size, chunks.sumOf { it.points.size } - (chunks.size - 1))
    }

    @Test
    fun `끊긴 조각끼리는 점을 같이 쓰지 않고 한 점짜리 조각은 선을 만들지 않는다`() {
        val a = coords(10)
        val b = coords(1, from = 20)
        val c = coords(5, from = 40)

        val chunks = LiveRouteChunks.of(data(plain(a), plain(b), plain(c)))

        assertEquals(listOf("0:0", "2:0"), chunks.map { it.id })
        assertTrue(chunks[0].points.none { it in chunks[1].points })
    }

    @Test
    fun `색·점선 경계는 묶음을 넘어가도 그대로 나눠 담는다`() {
        val points = coords(700)
        val spans =
            listOf(
                LiveRouteSpan(0, 450, RunMapPace.FAST, false),
                LiveRouteSpan(450, 520, RunMapPace.IN_RANGE, true),
                LiveRouteSpan(520, 699, RunMapPace.SLOW, false),
            )

        val chunks = LiveRouteChunks.of(data(LiveRoutePiece(points, spans)))

        assertEquals(
            listOf(LiveRouteSpan(0, 450, RunMapPace.FAST, false), LiveRouteSpan(450, 500, RunMapPace.IN_RANGE, true)),
            chunks[0].spans,
        )
        assertEquals(
            listOf(LiveRouteSpan(0, 20, RunMapPace.IN_RANGE, true), LiveRouteSpan(20, 199, RunMapPace.SLOW, false)),
            chunks[1].spans,
        )
    }

    @Test
    fun `점이 하나 늘면 마지막 묶음만 바뀐다`() {
        val before = LiveRouteChunks.of(data(plain(coords(1_200))))
        val after = LiveRouteChunks.of(data(plain(coords(1_201))))

        assertEquals(before.size, after.size)
        assertEquals(before.dropLast(1), after.dropLast(1))
        assertTrue(before.last() != after.last())
    }

    @Test
    fun `뒤늦게 열린 끊김으로 조각이 나뉘면 그 뒤 묶음은 새로 만든다`() {
        val points = coords(1_200)
        val before = LiveRouteChunks.of(data(plain(points)))
        val after = LiveRouteChunks.of(data(plain(points.subList(0, 800)), plain(points.subList(800, 1_200))))

        assertEquals(before[0], after[0])
        assertEquals(listOf("0:0", "0:1", "1:0"), after.map { it.id })
        assertTrue(before[1] != after[1])
    }
}
