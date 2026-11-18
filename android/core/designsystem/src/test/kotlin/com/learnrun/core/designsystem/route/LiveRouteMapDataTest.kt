package com.learnrun.core.designsystem.route

import com.learnrun.core.designsystem.component.RunMapPace
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

// 017 T013: 달리는 중 지도 표시 모델은 중첩된 좌표·경계까지 어떤 toString에도 위경도를 내지 않는다(FR-013).
class LiveRouteMapDataTest {
    private val a = RouteCoordinate(37.123456, 127.654321)
    private val b = RouteCoordinate(37.124567, 127.655432)

    private val data =
        LiveRouteMapData(
            pieces = listOf(LiveRoutePiece(listOf(a, b), listOf(LiveRouteSpan(0, 1, RunMapPace.IN_RANGE, dashed = false)))),
            kilometers = listOf(LiveRouteKilometerMark(1, b, 400.0)),
            current = LiveRouteCurrentMark(b, 5.0, 90.0),
        )

    @Test
    fun `좌표를 가진 모든 값의 toString에 위경도가 나오지 않는다`() {
        val texts =
            listOf(data, data.pieces, data.pieces.first(), data.kilometers, data.current, data.bounds, a).map { it.toString() }

        texts.forEach { text ->
            assertFalse(text.contains("37.12"), text)
            assertFalse(text.contains("127.65"), text)
        }
        assertEquals("LiveRouteMapData(pieces=1, points=2, kilometers=1)", data.toString())
    }

    @Test
    fun `경계는 모든 조각의 점을 덮고 빈 경로는 경계가 없다`() {
        val box = data.bounds!!

        assertEquals(a.latitude, box.south, 0.0)
        assertEquals(b.longitude, box.east, 0.0)
        assertNull(LiveRouteMapData.EMPTY.bounds)
    }
}
