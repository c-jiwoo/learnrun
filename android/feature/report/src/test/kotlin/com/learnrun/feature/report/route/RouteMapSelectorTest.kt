package com.learnrun.feature.report.route

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.learnrun.core.designsystem.route.RouteCanvasTestTags
import com.learnrun.core.designsystem.route.RouteMapData
import com.learnrun.core.designsystem.route.RouteSample
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.report.ResultFixtures
import com.learnrun.feature.report.ResultUiStateFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

// T083: 경로 지도 선택. 플래그·키·초기화·ABI 조건으로 카카오맵과 RouteCanvas를 고르고, 지도 실패는 RouteCanvas로 바꾸며 다른 블록을 막지 않는다.
// 경로 좌표는 서버 API·로그로 나가지 않는다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class RouteMapSelectorTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val arm = listOf("arm64-v8a", "armeabi-v7a")
    private val route = RouteMapData.from((0..5).map { RouteSample(37.5 + it * 0.0001, 127.0, it * 1_000L) })

    @Test
    fun `플래그가 꺼져 있으면 키가 있고 초기화돼 있어도 RouteCanvas다`() {
        assertEquals(RouteMapKind.CANVAS, RouteMapSelector.choose(enabled = false, appKey = "key", sdkInitialized = true, abis = arm))
    }

    @Test
    fun `앱 키가 비었거나 초기화에 실패했거나 지원하지 않는 ABI면 RouteCanvas다`() {
        assertEquals(RouteMapKind.CANVAS, RouteMapSelector.choose(enabled = true, appKey = "", sdkInitialized = true, abis = arm))
        assertEquals(RouteMapKind.CANVAS, RouteMapSelector.choose(enabled = true, appKey = "  ", sdkInitialized = true, abis = arm))
        assertEquals(RouteMapKind.CANVAS, RouteMapSelector.choose(enabled = true, appKey = "key", sdkInitialized = false, abis = arm))
        assertEquals(
            RouteMapKind.CANVAS,
            RouteMapSelector.choose(enabled = true, appKey = "key", sdkInitialized = true, abis = listOf("x86_64")),
        )
    }

    @Test
    fun `키가 있고 초기화에 성공했으면 카카오맵이다`() {
        assertEquals(RouteMapKind.KAKAO, RouteMapSelector.choose(enabled = true, appKey = "key", sdkInitialized = true, abis = arm))
    }

    @Test
    fun `테스트 빌드는 플래그가 꺼져 있어 RouteCanvas다`() {
        assertEquals(RouteMapKind.CANVAS, RouteMapSelector.current())
    }

    @Test
    fun `카카오맵을 고르면 카카오맵을 그린다`() {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                RouteMap(route = route, kind = RouteMapKind.KAKAO, kakaoMap = {
                    _,
                    modifier,
                    _,
                    ->
                    Text("map", modifier.testTag("fake_kakao"))
                })
            }
        }

        composeRule.onNodeWithTag("fake_kakao").assertExists()
        composeRule.onNodeWithTag(RouteCanvasTestTags.CANVAS).assertDoesNotExist()
    }

    @Test
    fun `지도 오류가 나면 RouteCanvas로 바꾸고 다른 블록은 그대로 보인다`() {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                Column {
                    RouteMap(
                        route = route,
                        kind = RouteMapKind.KAKAO,
                        kakaoMap = { _, modifier, onMapError ->
                            Text("map", modifier.testTag("fake_kakao"))
                            LaunchedEffect(Unit) { onMapError() }
                        },
                    )
                    Text("요약", Modifier.testTag("next_block"))
                }
            }
        }

        composeRule.onNodeWithTag(RouteCanvasTestTags.CANVAS).assertExists()
        composeRule.onNodeWithTag("fake_kakao").assertDoesNotExist()
        composeRule.onNodeWithTag("next_block").assertExists()
    }

    @Test
    fun `경로 점이 없으면 카카오맵을 띄우지 않고 경로 없음이다`() {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                RouteMap(route = RouteMapData.EMPTY, kind = RouteMapKind.KAKAO, kakaoMap = {
                    _,
                    modifier,
                    _,
                    ->
                    Text("map", modifier.testTag("fake_kakao"))
                })
            }
        }

        composeRule.onNodeWithText("경로 없음").assertExists()
        composeRule.onNodeWithTag("fake_kakao").assertDoesNotExist()
    }

    @Test
    fun `경로 좌표는 문자열·로그·네트워크로 나가지 않는다`() {
        val state = ResultUiStateFactory.route(ResultFixtures.tracking())
        assertFalse(state.toString().contains("37.5"))

        // 경로 지도 코드에는 로그·네트워크 호출이 없다. 좌표는 SDK와 Canvas 안에서만 쓴다.
        val sources =
            listOf(
                File("src/main/kotlin/com/learnrun/feature/report/route"),
                File("../../core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/route"),
            ).flatMap { dir -> dir.walk().filter { it.extension == "kt" }.toList() }
        assert(sources.isNotEmpty())
        val forbidden = listOf("Log.", "println(", "Timber", "HttpURLConnection", "OkHttp", "Retrofit", "Repository")
        sources.forEach { file ->
            val text = file.readText()
            forbidden.forEach { word -> assertFalse("${file.name}: $word", text.contains(word)) }
        }
    }
}
