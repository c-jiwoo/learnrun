package com.learnrun.core.domain.tracking

import com.learnrun.core.domain.model.Id
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

// 017 T008: 진행 중 경로 모델. 시작은 빈 경로이고, 좌표는 어떤 toString에도 나오지 않는다(data-model 1·6절, FR-013).
class LiveRouteTest {
    private val runId = Id(UUID.fromString("00000000-0000-0000-0000-000000000017"))
    private val point = LiveRoutePoint(37.123456, 127.654321, 5.0, 1_000L, PaceState.IN_RANGE, null, weak = false)

    @Test
    fun `시작 경로는 점·끊긴 구간·1km 표시가 없고 GPS를 찾는 중이다`() {
        val route = LiveRoute.empty(runId)

        assertEquals(runId, route.runId)
        assertTrue(route.points.isEmpty())
        assertTrue(route.gaps.isEmpty())
        assertTrue(route.kilometers.isEmpty())
        assertNull(route.current.point)
        assertEquals(LiveGpsState.SEARCH, route.current.gpsState)
    }

    @Test
    fun `좌표를 가진 모든 타입의 toString에 위경도가 나오지 않는다`() {
        val route =
            LiveRoute(
                runId = runId,
                points = listOf(point),
                gaps = listOf(LiveRouteGap(LiveRouteGapKind.SIGNAL_LOST, 2_000L, null)),
                kilometers = listOf(LiveRouteKilometer(1, point, 360.0)),
                current = LiveRouteCurrent(point, 90.0, LiveGpsState.AVAILABLE),
            )

        val texts = listOf(route, point, route.kilometers.first(), route.current, route.points, route.kilometers).map { it.toString() }

        texts.forEach { text ->
            assertFalse(text.contains("37.12"), text)
            assertFalse(text.contains("127.65"), text)
        }
        assertEquals("LiveRoute(points=1, gaps=1, kilometers=1)", route.toString())
    }
}
