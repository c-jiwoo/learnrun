package com.learnrun.feature.tracking.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import com.learnrun.core.designsystem.component.LiveRouteCameraMode
import com.learnrun.core.designsystem.route.LiveRouteCurrentMark
import com.learnrun.core.designsystem.route.LiveRouteKilometerMark
import com.learnrun.core.designsystem.route.LiveRouteMapData
import com.learnrun.core.designsystem.route.LiveRoutePiece
import com.learnrun.core.designsystem.route.LiveRouteSpan
import com.learnrun.core.designsystem.route.RouteCoordinate
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.tracking.LiveGpsState
import com.learnrun.core.domain.tracking.LiveRouteCurrent
import com.learnrun.core.domain.tracking.LiveRoutePoint
import com.learnrun.core.domain.tracking.MetronomeView
import com.learnrun.core.domain.tracking.Remaining
import com.learnrun.core.domain.tracking.RunSessionSnapshot
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.fixtures.tracking.TrackingStarts
import com.learnrun.feature.tracking.ui.map.KakaoRunMapRenderer
import com.learnrun.feature.tracking.ui.map.LiveRouteCameraState
import com.learnrun.feature.tracking.ui.map.LiveRouteMapTestTags
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 017 T046: 펼친 지도. 실측 1km 페이스만 띄우고, 손으로 움직이면 직접 움직임, "내 위치"면 따라가기, 지도 오류는 작은 지도와 같이 쓴다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExpandedMapTest {
    @get:Rule
    val compose = createComposeRule()

    private val snapshot =
        RunSessionSnapshot(
            runId = TrackingStarts.RUN_ID,
            kind = RunKind.MAINTENANCE,
            mode = RunMode.PHONE,
            state = RunSessionState.RUNNING,
            pauseKind = null,
            stopped = false,
            signalLost = false,
            elapsedMs = 900_000,
            movingMs = 900_000,
            distanceMeters = 2_150.0,
            currentPaceSecPerKm = 425.0,
            averagePaceSecPerKm = 431.4,
            paceState = null,
            targetPace = TrackingStarts.TARGET_PACE,
            cadenceSpm = 168.4,
            cadenceSource = CadenceSource.PHONE,
            heartRateBpm = null,
            remaining = Remaining.Time(10 * 60_000L),
            goalCompleted = false,
            currentSplitIndex = 2,
            firstKilometer = false,
            metronome = MetronomeView(false, 170),
            policyView = null,
        )
    private val points = (0..40).map { RouteCoordinate(37.5 + it * 0.0005, 127.0 + it * 0.0002) }
    private val route =
        LiveRouteMapData(
            pieces = listOf(LiveRoutePiece(points, listOf(LiveRouteSpan(0, 40, null, false)))),
            kilometers = listOf(LiveRouteKilometerMark(1, points[18], null), LiveRouteKilometerMark(2, points[36], 410.0)),
            current = LiveRouteCurrentMark(points.last(), 5.0, 30.0),
        )
    private val current = LiveRouteCurrent(LiveRoutePoint(37.52, 127.008, 5.0, 0L, null, null, false), 30.0, LiveGpsState.AVAILABLE)

    private var uiState by mutableStateOf(RunUiState(snapshot = snapshot, route = route, routeCurrent = current))
    private val camera = LiveRouteCameraState()

    private fun show(
        kakao: KakaoRunMapRenderer? = null,
        onMapError: () -> Unit = {},
    ) {
        compose.setContent {
            ExpandedMap(uiState, snapshot, RunDemo.extras, onCollapse = {}, kakaoMap = kakao, onMapError = onMapError, camera = camera)
        }
    }

    @Test
    fun `끝난 1km만 순서대로 페이스를 띄우고 페이스가 없는 1km도 자리를 지킨다`() {
        show()

        compose.onNodeWithTag(LiveRouteMapTestTags.TRACK).assertExists()
        compose.onNodeWithText("1 km").assertExists()
        compose.onNodeWithText("2 km").assertExists()
        compose.onNodeWithText("6'50\"").assertExists()
        assertEquals(LiveRouteCameraMode.FIT_ALL, camera.mode)
    }

    @Test
    fun `손으로 끌면 직접 움직임이 되고 내 위치를 누르면 따라가기로 돌아간다`() {
        show()

        compose.onNodeWithTag(LiveRouteMapTestTags.TRACK).performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals(LiveRouteCameraMode.FREE, camera.mode)

        compose.onNodeWithTag(RunScreenTags.MAP_LOCATE).performClick()
        assertEquals(LiveRouteCameraMode.FOLLOW, camera.mode)
    }

    @Test
    fun `펼친 지도에서 지도 오류가 나면 작은 지도와 같은 오류 상태로 대체 화면이 된다`() {
        var errors = 0
        val failing: KakaoRunMapRenderer = { _, onMapError, _, modifier ->
            Box(modifier)
            LaunchedEffect(Unit) { onMapError() }
        }
        show(failing) {
            errors += 1
            uiState = uiState.copy(mapFailed = true)
        }

        compose.waitForIdle()

        assertEquals(1, errors)
        compose.onNodeWithTag(LiveRouteMapTestTags.TRACK).assertExists()
        compose.onNodeWithTag(LiveRouteMapTestTags.KAKAO).assertDoesNotExist()
    }
}
