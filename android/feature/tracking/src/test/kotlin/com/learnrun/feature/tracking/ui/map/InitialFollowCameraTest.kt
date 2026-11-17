package com.learnrun.feature.tracking.ui.map

import com.learnrun.core.designsystem.component.LiveRouteCameraMode
import com.learnrun.core.designsystem.component.RunMapDot
import com.learnrun.core.designsystem.route.LiveRouteCurrentMark
import com.learnrun.core.designsystem.route.LiveRouteMapData
import com.learnrun.core.designsystem.route.RouteCoordinate
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

// S15P31E104-683: 위치를 알면 지도를 처음부터 그 자리에 띄워 SDK 기본 위치를 거쳐 다시 그리지 않는다.
class InitialFollowCameraTest {
    private val here = RouteCoordinate(37.5, 127.03)

    private fun args(
        current: RouteCoordinate?,
        mode: LiveRouteCameraMode = LiveRouteCameraMode.FOLLOW,
    ) = LiveRouteMapArgs(
        route = LiveRouteMapData(emptyList(), emptyList(), current?.let { LiveRouteCurrentMark(it, 5.0, null) }),
        dot = RunMapDot.PIN,
        tag = null,
        contentDescription = "",
        mode = mode,
    )

    @Test
    fun `따라가기에서 위치를 알고 가운데 보정이 필요 없으면 그 위치로 시작한다`() {
        assertEquals(here, initialFollowCamera(args(here), centered = true))
    }

    @Test
    fun `위치를 모르면 처음 카메라를 정하지 않는다`() {
        assertNull(initialFollowCamera(args(null), centered = true))
    }

    @Test
    fun `가운데 보정이 필요하거나 따라가기가 아니면 처음 카메라를 정하지 않는다`() {
        assertNull(initialFollowCamera(args(here), centered = false))
        assertNull(initialFollowCamera(args(here, LiveRouteCameraMode.FIT_ALL), centered = true))
    }
}
