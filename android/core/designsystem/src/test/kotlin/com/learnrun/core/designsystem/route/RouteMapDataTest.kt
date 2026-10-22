package com.learnrun.core.designsystem.route

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T083(일부): 경로 지도 공통 모델. 출발·도착, SIGNAL_LOST와 시각 차 10초 초과로 끊긴 구간, 경로 없음, 좌표를 문자열로 내보내지 않음.
class RouteMapDataTest {
    private fun sample(
        index: Int,
        atSec: Long,
    ) = RouteSample(latitude = 37.5 + index * 0.0001, longitude = 127.0 + index * 0.0001, atEpochMs = atSec * 1_000)

    @Test
    fun `점이 이어지면 조각 하나에 출발과 도착이 있다`() {
        val route = RouteMapData.from((0..4).map { sample(it, it.toLong()) })

        assertEquals(1, route.pieces.size)
        assertEquals(5, route.pieces.single().size)
        assertEquals(0, route.breaks.size)
        assertEquals(route.pieces.first().first(), route.start)
        assertEquals(route.pieces.last().last(), route.end)
        assertFalse(route.isEmpty)
    }

    @Test
    fun `연속 점 시각 차가 10초를 넘으면 끊긴 구간으로 나눈다`() {
        // 0·1·2초 뒤 13초(차 11초), 그다음 14초. 차가 정확히 10초면 끊지 않는다.
        val route = RouteMapData.from(listOf(sample(0, 0), sample(1, 1), sample(2, 2), sample(3, 13), sample(4, 14), sample(5, 24)))

        assertEquals(2, route.pieces.size)
        assertEquals(listOf(3, 3), route.pieces.map { it.size })
        assertEquals(1, route.breaks.size)
        assertEquals(route.pieces[0].last(), route.breaks.single().from)
        assertEquals(route.pieces[1].first(), route.breaks.single().to)
    }

    @Test
    fun `SIGNAL_LOST 구간에 걸친 점 사이는 끊는다`() {
        val points = (0..5).map { sample(it, it * 2L) }
        // 4초~6초 사이 신호 끊김: 점 2(4초)와 점 3(6초) 사이가 걸친다.
        val route = RouteMapData.from(points, signalLost = listOf(4_500L..5_500L))

        assertEquals(listOf(3, 3), route.pieces.map { it.size })
        assertEquals(1, route.breaks.size)
    }

    @Test
    fun `점이 없으면 경로 없음이고 점 하나면 출발과 도착이 같다`() {
        val empty = RouteMapData.from(emptyList())
        assertTrue(empty.isEmpty)
        assertNull(empty.start)
        assertNull(empty.end)

        val single = RouteMapData.from(listOf(sample(0, 0)))
        assertFalse(single.isEmpty)
        assertEquals(single.start, single.end)
    }

    @Test
    fun `시각 순서가 섞여 들어와도 시각 순으로 잇는다`() {
        val route = RouteMapData.from(listOf(sample(2, 2), sample(0, 0), sample(1, 1)))

        val expected = listOf(sample(0, 0), sample(1, 1), sample(2, 2)).map { RouteCoordinate(it.latitude, it.longitude) }
        assertEquals(expected, route.pieces.single())
    }

    @Test
    fun `경계 상자는 모든 점을 감싼다`() {
        val route = RouteMapData.from((0..3).map { sample(it, it.toLong()) })
        val box = route.bounds!!

        assertEquals(37.5, box.south, 1e-9)
        assertEquals(37.5003, box.north, 1e-9)
        assertEquals(127.0, box.west, 1e-9)
        assertEquals(127.0003, box.east, 1e-9)
    }

    @Test
    fun `문자열로 바꿔도 좌표가 나오지 않는다`() {
        val route = RouteMapData.from((0..3).map { sample(it, it.toLong()) })

        listOf(route.toString(), route.start.toString(), route.breaks.toString(), route.bounds.toString()).forEach { text ->
            assertFalse("37.5" in text, text)
            assertFalse("127.0" in text, text)
        }
    }
}
