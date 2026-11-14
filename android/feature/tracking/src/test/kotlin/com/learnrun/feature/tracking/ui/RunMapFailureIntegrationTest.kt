package com.learnrun.feature.tracking.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.learnrun.core.designsystem.route.LiveRouteCurrentMark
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
import com.learnrun.feature.tracking.ui.map.LiveRouteMapTestTags
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 017 T040: 달리기 화면에서 지도 오류가 나도 남은 시간·지표·일시정지·종료는 그대로이고, 지도 자리만 실제 경로 대체 화면이 된다(FR-011·FR-012).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RunMapFailureIntegrationTest {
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
            elapsedMs = 61_000,
            movingMs = 61_000,
            distanceMeters = 1_234.0,
            currentPaceSecPerKm = 425.0,
            averagePaceSecPerKm = 431.4,
            paceState = null,
            targetPace = TrackingStarts.TARGET_PACE,
            cadenceSpm = 168.4,
            cadenceSource = CadenceSource.PHONE,
            heartRateBpm = null,
            remaining = Remaining.Time(24 * 60_000L - 1_000),
            goalCompleted = false,
            currentSplitIndex = 1,
            firstKilometer = false,
            metronome = MetronomeView(false, 170),
            policyView = null,
        )
    private val points = (0..5).map { RouteCoordinate(37.5 + it * 0.0001, 127.0) }
    private val route =
        LiveRouteMapData(
            pieces = listOf(LiveRoutePiece(points, listOf(LiveRouteSpan(0, 5, null, false)))),
            kilometers = emptyList(),
            current = LiveRouteCurrentMark(points.last(), 5.0, 0.0),
        )
    private val current = LiveRouteCurrent(LiveRoutePoint(37.5005, 127.0, 5.0, 5_000L, null, null, false), 0.0, LiveGpsState.AVAILABLE)

    private var uiState by mutableStateOf(RunUiState())
    private var pauses = 0
    private var mapErrors = 0

    private val failingKakao: KakaoRunMapRenderer = { _, onMapError, _, modifier ->
        Box(modifier)
        LaunchedEffect(Unit) { onMapError() }
    }

    private fun show(kakao: KakaoRunMapRenderer?) {
        compose.setContent {
            RunScreen(
                state = uiState,
                onPause = { pauses += 1 },
                onResume = {},
                onFinish = {},
                onRecover = {},
                onDismissNotice = {},
                kakaoMap = kakao,
                onMapError = {
                    mapErrors += 1
                    uiState = uiState.copy(mapFailed = true)
                },
            )
        }
    }

    @Test
    fun `지도 오류가 나면 지도 자리만 대체 화면이 되고 남은 시간·일시정지는 그대로다`() {
        uiState = RunUiState(snapshot = snapshot, route = route, routeCurrent = current)
        show(failingKakao)

        compose.waitForIdle()

        assertEquals(1, mapErrors)
        compose.onNodeWithTag(LiveRouteMapTestTags.TRACK).assertExists()
        compose.onNodeWithTag(LiveRouteMapTestTags.KAKAO).assertDoesNotExist()
        compose.onNodeWithTag(RunScreenTags.REMAINING).assertExists()
        compose.onNodeWithTag(RunScreenTags.DISTANCE).assertExists()
        compose.onNodeWithTag(RunScreenTags.PAUSE).performClick()
        assertEquals(1, pauses)
    }

    @Test
    fun `카카오맵 렌더러가 없으면 처음부터 대체 화면에 실제 경로와 지금 위치를 그린다`() {
        uiState = RunUiState(snapshot = snapshot, route = route, routeCurrent = current)
        show(kakao = null)

        compose.onNodeWithTag(LiveRouteMapTestTags.TRACK).assertExists()
        compose.onNodeWithContentDescription("GPS 정상", substring = true).assertExists()
        assertEquals(0, mapErrors)
    }

    @Test
    fun `위치 권한·위치 서비스가 꺼지면 대체 화면이라도 위치 표시와 GPS 문장을 붙이지 않는다`() {
        uiState = RunUiState(snapshot = snapshot, route = route, routeCurrent = current, locationLost = true)
        show(kakao = null)

        compose.onNodeWithTag(RunScreenTags.LOCATION_LOST).assertExists()
        compose.onNodeWithContentDescription("GPS 정상", substring = true).assertDoesNotExist()
    }

    @Test
    fun `GPS가 끊기면 대체 화면 설명에 회색 점 문장이 붙는다`() {
        uiState =
            RunUiState(snapshot = snapshot, route = route, routeCurrent = current.copy(gpsState = LiveGpsState.LOST, headingDegrees = null))
        show(kakao = null)

        compose.onNodeWithContentDescription("GPS가 끊겼어요", substring = true).assertExists()
    }

    // S15P31E104-602: 끊긴 동안 움직인 시간은 계속 늘지만 말풍선 "MM:SS에서 멈춤"은 끊긴 순간의 값에 고정한다.
    @Test
    fun `GPS가 끊기면 말풍선은 끊긴 순간의 움직인 시간에 고정하고 돌아오면 지금 시간을 보인다`() {
        val lost = current.copy(gpsState = LiveGpsState.LOST, headingDegrees = null)
        uiState =
            RunUiState(
                snapshot = snapshot.copy(signalLost = true, movingMs = 61_000, signalLostAtMovingMs = 61_000),
                route = route,
                routeCurrent = lost,
            )
        show(kakao = null)
        compose.onNodeWithText("01:01에서 멈춤").assertExists()

        // 39초 더 달려 움직인 시간은 01:40이 됐어도 말풍선은 그대로다.
        uiState = uiState.copy(snapshot = snapshot.copy(signalLost = true, movingMs = 100_000, signalLostAtMovingMs = 61_000))
        compose.onNodeWithText("01:01에서 멈춤").assertExists()
        compose.onNodeWithText("01:40에서 멈춤").assertDoesNotExist()

        uiState = uiState.copy(snapshot = snapshot.copy(movingMs = 104_000), routeCurrent = current)
        compose.onNodeWithText("지금 01:44").assertExists()
        compose.onNodeWithText("멈춤", substring = true).assertDoesNotExist()
    }
}
