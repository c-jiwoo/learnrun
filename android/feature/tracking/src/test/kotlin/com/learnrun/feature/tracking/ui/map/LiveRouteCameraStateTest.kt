package com.learnrun.feature.tracking.ui.map

import com.learnrun.core.designsystem.component.LiveRouteCameraMode
import com.learnrun.core.designsystem.component.LiveRouteFreeView
import com.learnrun.core.designsystem.route.RouteCoordinate
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// 017 T045: 펼친 지도 카메라. 펼치면 전체 맞춤, 손으로 움직이면 직접 움직임, "내 위치"면 따라가기(data-model 3절, FR-008).
class LiveRouteCameraStateTest {
    private val moved = LiveRouteFreeView(RouteCoordinate(37.5, 127.0), 2f)

    @Test
    fun `펼치면 달린 길 전체를 맞춘다`() {
        val camera = LiveRouteCameraState()

        assertEquals(LiveRouteCameraMode.FIT_ALL, camera.mode)
        assertFalse(camera.locating)
    }

    @Test
    fun `손으로 움직이면 직접 움직임이 되고 고른 화면을 들고 있는다`() {
        val camera = LiveRouteCameraState()

        camera.onUserMove(moved)

        assertEquals(LiveRouteCameraMode.FREE, camera.mode)
        assertEquals(moved, camera.freeView)
    }

    @Test
    fun `내 위치를 누르면 따라가기로 돌아가고 정확도 원을 잠깐 넓힌다`() {
        val camera = LiveRouteCameraState()
        camera.onUserMove(moved)

        camera.locate()

        assertEquals(LiveRouteCameraMode.FOLLOW, camera.mode)
        assertEquals(LiveRouteFreeView.NONE, camera.freeView)
        assertTrue(camera.locating)
        camera.locateShown()
        assertFalse(camera.locating)
    }

    @Test
    fun `다시 손으로 움직이면 정확도 원 강조를 끈다`() {
        val camera = LiveRouteCameraState()
        camera.locate()

        camera.onUserMove(moved)

        assertFalse(camera.locating)
    }

    @Test
    fun `화면을 다시 만들면 모드는 그대로이고 손으로 옮긴 화면은 전체 맞춤으로 돌아간다`() {
        val follow = LiveRouteCameraState().apply { locate() }
        val free = LiveRouteCameraState().apply { onUserMove(moved) }

        val restoredFollow = with(LiveRouteCameraState.Saver) { restore(saveFor(follow))!! }
        val restoredFree = with(LiveRouteCameraState.Saver) { restore(saveFor(free))!! }

        assertEquals(LiveRouteCameraMode.FOLLOW, restoredFollow.mode)
        assertEquals(LiveRouteCameraMode.FIT_ALL, restoredFree.mode)
    }

    private fun saveFor(state: LiveRouteCameraState): String =
        with(LiveRouteCameraState.Saver) {
            androidx.compose.runtime.saveable
                .SaverScope { true }
                .save(state)!!
        }
}
