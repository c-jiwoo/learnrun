package com.learnrun.feature.tracking.ui.map

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.component.RunMapDot
import com.learnrun.core.designsystem.route.LiveRouteCurrentMark
import com.learnrun.core.designsystem.route.LiveRouteMapData
import com.learnrun.core.designsystem.route.LiveRoutePiece
import com.learnrun.core.designsystem.route.LiveRouteSpan
import com.learnrun.core.designsystem.route.RouteCoordinate
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.map.KakaoMapAvailability
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 017 T039: 카카오맵을 못 쓰거나 지도 오류가 나면 지도 자리만 대체 화면으로 바뀌고 다른 블록은 그대로다(FR-009~FR-012).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class LiveRouteFallbackTest {
    @get:Rule
    val compose = createComposeRule()

    private val points = (0..5).map { RouteCoordinate(37.5 + it * 0.0001, 127.0) }
    private val route =
        LiveRouteMapData(
            pieces = listOf(LiveRoutePiece(points, listOf(LiveRouteSpan(0, 5, null, false)))),
            kilometers = emptyList(),
            current = LiveRouteCurrentMark(points.last(), 5.0, 0.0),
        )
    private val args = LiveRouteMapArgs(route, RunMapDot.RUN, "지금 12:06", "지도. 지금까지 0.1km")

    private var kakaoCalls = 0
    private var received: LiveRouteMapArgs? = null

    private val failingKakao: KakaoRunMapRenderer = { a, onMapError, _, modifier ->
        kakaoCalls += 1
        received = a
        Box(modifier.size(10.dp))
        LaunchedEffect(Unit) { onMapError() }
    }

    @Test
    fun `카카오맵 렌더러가 없으면(플래그 꺼짐·release·키 없음·지원하지 않는 기기) 대체 화면이다`() {
        compose.setContent {
            LearnRunTheme { LiveRouteMap(args, kakao = null, mapFailed = false, onMapError = {}, modifier = Modifier.size(360.dp, 240.dp)) }
        }

        compose.onNodeWithTag(LiveRouteMapTestTags.TRACK).assertExists()
        compose.onNodeWithTag(LiveRouteMapTestTags.KAKAO).assertDoesNotExist()
        compose.onNodeWithContentDescription("지도. 지금까지 0.1km", substring = true).assertExists()
    }

    @Test
    fun `테스트 빌드는 카카오맵을 쓸 수 없다고 판정한다`() {
        assertFalse(KakaoMapAvailability.current())
    }

    @Test
    fun `이번 run에 지도 오류가 이미 났으면 렌더러가 있어도 카카오맵을 만들지 않는다`() {
        compose.setContent {
            LearnRunTheme {
                LiveRouteMap(
                    args,
                    kakao = failingKakao,
                    mapFailed = true,
                    onMapError = {},
                    modifier = Modifier.size(360.dp, 240.dp),
                )
            }
        }

        compose.onNodeWithTag(LiveRouteMapTestTags.TRACK).assertExists()
        assertEquals(0, kakaoCalls)
    }

    @Test
    fun `지도 오류가 나면 지도 자리만 대체 화면으로 바뀌고 다른 블록은 그대로다`() {
        var failed by mutableStateOf(false)
        compose.setContent {
            LearnRunTheme {
                Column {
                    LiveRouteMap(
                        args,
                        kakao = failingKakao,
                        mapFailed = failed,
                        onMapError = { failed = true },
                        modifier = Modifier.size(360.dp, 240.dp),
                    )
                    Text("남은 시간 12:00", Modifier.testTag("remaining"))
                }
            }
        }

        compose.waitForIdle()

        compose.onNodeWithTag(LiveRouteMapTestTags.TRACK).assertExists()
        compose.onNodeWithTag(LiveRouteMapTestTags.KAKAO).assertDoesNotExist()
        compose.onNodeWithText("남은 시간 12:00").assertExists()
        assertEquals(1, kakaoCalls)
        assertEquals(args, received)
    }

    @Test
    fun `대체 화면의 접근성 문장은 GPS 상태에 따라 붙는다`() {
        var dot by mutableStateOf(RunMapDot.LOST)
        compose.setContent {
            LearnRunTheme {
                LiveRouteMap(
                    args.copy(dot = dot),
                    kakao = null,
                    mapFailed = false,
                    onMapError = {},
                    modifier = Modifier.size(360.dp, 240.dp),
                )
            }
        }

        compose.onNodeWithContentDescription("GPS가 끊겼어요", substring = true).assertExists()
        dot = RunMapDot.NONE
        compose.waitForIdle()
        compose.onNodeWithContentDescription("GPS가 끊겼어요", substring = true).assertDoesNotExist()
    }

    @Test
    fun `렌더러에 넘기는 값의 toString에 좌표가 나오지 않는다`() {
        assertFalse(args.toString().contains("37.5"))
        assertNull(received)
    }
}
