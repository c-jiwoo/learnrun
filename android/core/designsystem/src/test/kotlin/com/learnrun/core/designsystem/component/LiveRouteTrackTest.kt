package com.learnrun.core.designsystem.component

import com.learnrun.core.designsystem.route.LiveRouteCurrentMark
import com.learnrun.core.designsystem.route.LiveRouteMapData
import com.learnrun.core.designsystem.route.LiveRoutePiece
import com.learnrun.core.designsystem.route.LiveRouteSpan
import com.learnrun.core.designsystem.route.RouteCoordinate
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.cos

// 017 T037: 카카오맵 대신 그리는 지도의 투영. 첫 점 기준 동쪽 x·남쪽 y(m), 북쪽이 위, 가려지는 여백 밖에 맞춘다.
class LiveRouteTrackTest {
    private val origin = RouteCoordinate(37.5, 127.0)
    private val view = LiveRouteView(width = 390f, height = 300f, padTop = 100f, padBottom = 40f, padSide = 34f)

    private fun route(
        points: List<RouteCoordinate>,
        current: RouteCoordinate? = points.lastOrNull(),
    ) = LiveRouteMapData(
        pieces =
            if (points.isEmpty()) {
                emptyList()
            } else {
                listOf(
                    LiveRoutePiece(points, listOf(LiveRouteSpan(0, points.lastIndex, null, false))),
                )
            },
        kilometers = emptyList(),
        current = current?.let { LiveRouteCurrentMark(it, 5.0, null) },
    )

    @Test
    fun `동쪽은 x가 늘고 북쪽은 y가 줄며 경도 길이는 위도 cos로 줄인다`() {
        val projection = LiveRouteProjection(origin.latitude, origin.longitude, 1.0, 0.0, 0.0)
        val oneDegree = LiveRouteProjection.METERS_PER_DEGREE

        val east = projection.meters(RouteCoordinate(37.5, 127.001))
        val north = projection.meters(RouteCoordinate(37.501, 127.0))

        assertEquals(0.001 * oneDegree * cos(37.5 * PI / 180), east.x.toDouble(), 0.01)
        assertEquals(0f, east.y, 1e-3f)
        assertEquals(-0.001 * oneDegree, north.y.toDouble(), 0.01)
    }

    @Test
    fun `따라가기는 지금 위치를 위 카드·아래 여백을 뺀 영역 가운데에 둔다`() {
        val points = listOf(origin, RouteCoordinate(37.501, 127.001))

        val projection = LiveRouteProjection.of(route(points), LiveRouteCameraMode.FOLLOW, view)
        val me = projection.screen(points.last())

        assertEquals(195f, me.x, 1e-3f)
        assertEquals(100f + (300f - 100f - 40f) / 2f, me.y, 1e-3f)
        assertEquals(LiveRouteProjection.FOLLOW_SCALE, projection.scale, 0.0)
    }

    @Test
    fun `전체 맞춤은 달린 길 전체를 여백 안에 넣는다`() {
        val points = (0..20).map { RouteCoordinate(37.5 + it * 0.0005, 127.0 + it * 0.0004) }

        val projection = LiveRouteProjection.of(route(points), LiveRouteCameraMode.FIT_ALL, view)
        val screen = points.map(projection::screen)

        assertTrue(screen.all { it.x >= view.padSide - 0.01f && it.x <= view.width - view.padSide + 0.01f })
        assertTrue(screen.all { it.y >= view.padTop - 0.01f && it.y <= view.height - view.padBottom + 0.01f })
    }

    @Test
    fun `점이 없거나 한 점이어도 0으로 나누지 않고 가운데에 둔다`() {
        val empty = LiveRouteProjection.of(LiveRouteMapData.EMPTY, LiveRouteCameraMode.FIT_ALL, view)
        val one = LiveRouteProjection.of(route(listOf(origin)), LiveRouteCameraMode.FIT_ALL, view)

        assertTrue(empty.scale.isFinite())
        val me = one.screen(origin)
        assertEquals(view.centerX, me.x, 1e-3f)
        assertEquals(view.centerY, me.y, 1e-3f)
    }

    @Test
    fun `손으로 옮긴 화면은 고른 중심과 배율을 따른다`() {
        val points = listOf(origin, RouteCoordinate(37.502, 127.002))
        val center = RouteCoordinate(37.501, 127.001)

        val projection = LiveRouteProjection.of(route(points), LiveRouteCameraMode.FREE, view, LiveRouteFreeView(center, 2f))

        val at = projection.screen(center)
        assertEquals(view.centerX, at.x, 1e-3f)
        assertEquals(view.centerY, at.y, 1e-3f)
        assertEquals(LiveRouteProjection.FOLLOW_SCALE * 2, projection.scale, 1e-9)
    }

    @Test
    fun `북쪽 방위 0도는 화면 위쪽, 동쪽 90도는 오른쪽 각도다`() {
        assertEquals((-PI / 2).toFloat(), screenAngle(0.0), 1e-6f)
        assertEquals(0f, screenAngle(90.0), 1e-6f)
    }

    @Test
    fun `투영과 손으로 옮긴 화면의 toString에 좌표가 나오지 않는다`() {
        val texts =
            listOf(
                LiveRouteProjection.of(route(listOf(origin)), LiveRouteCameraMode.FOLLOW, view).toString(),
                LiveRouteFreeView(RouteCoordinate(37.123456, 127.654321), 1f).toString(),
            )

        texts.forEach { assertFalse(it.contains("37.") || it.contains("127."), it) }
    }
}
