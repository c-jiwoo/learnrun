package com.learnrun.feature.tracking.ui.map

import com.learnrun.core.designsystem.route.LiveRouteCurrentMark
import com.learnrun.core.designsystem.route.RouteCoordinate
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

// 019 T020: 따라가기 카메라는 정확도 20m보다 나쁜 위치와 정확도 반경 안 흔들림으로는 옮기지 않는다(FR-009).
class FollowCameraTargetTest {
    private val start = RouteCoordinate(37.5, 127.0)

    // 위도 0.0001도는 약 11m다.
    private fun north(
        meters: Double,
        accuracy: Double,
    ) = LiveRouteCurrentMark(RouteCoordinate(start.latitude + meters / 111_195.0, start.longitude), accuracy, null)

    @Test
    fun `첫 위치는 정확도가 나빠도 그 자리로 간다`() {
        val follow = FollowCameraTarget()
        assertNull(follow.next(null))
        assertEquals(start, follow.next(LiveRouteCurrentMark(start, 45.0, null)))
    }

    @Test
    fun `정확도 반경 안 흔들림은 무시하고 반경보다 멀리 가면 옮긴다`() {
        val follow = FollowCameraTarget()
        follow.next(LiveRouteCurrentMark(start, 5.0, null))

        assertEquals(start, follow.next(north(4.0, 8.0)))
        val moved = north(12.0, 8.0)
        assertEquals(moved.at, follow.next(moved))
        // 같은 위치로 다시 불러도 그대로다.
        assertEquals(moved.at, follow.next(moved))
    }

    @Test
    fun `정확도가 20m보다 나쁘면 멀리 가도 옮기지 않는다`() {
        val follow = FollowCameraTarget()
        follow.next(LiveRouteCurrentMark(start, 5.0, null))

        assertEquals(start, follow.next(north(50.0, 25.0)))
        val good = north(50.0, FollowCameraTarget.MAX_ACCURACY_METERS)
        assertEquals(good.at, follow.next(good))
    }
}
