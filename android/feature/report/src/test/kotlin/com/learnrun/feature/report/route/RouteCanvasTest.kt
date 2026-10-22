package com.learnrun.feature.report.route

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.learnrun.core.designsystem.route.RouteCanvas
import com.learnrun.core.designsystem.route.RouteCanvasSemantics
import com.learnrun.core.designsystem.route.RouteCanvasTestTags
import com.learnrun.core.designsystem.route.RouteMapData
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.report.ResultFixtures
import com.learnrun.feature.report.ResultUiStateFactory
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// T083: RouteCanvas가 출발·도착, SIGNAL_LOST, 시각 차 10초 초과 끊김, "경로 없음"을 그린다.
// 기기 테스트 androidTest/route/RouteCanvasTest.kt와 같은 내용을 Robolectric으로 돌린다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class RouteCanvasTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun show(route: RouteMapData) {
        composeRule.setContent { LearnRunTheme(darkTheme = false) { RouteCanvas(route = route) } }
    }

    private fun drawn(
        pieces: Int,
        breaks: Int,
    ) = SemanticsMatcher.expectValue(RouteCanvasSemantics.Pieces, pieces) and
        SemanticsMatcher.expectValue(RouteCanvasSemantics.Breaks, breaks) and
        SemanticsMatcher.expectValue(RouteCanvasSemantics.HasStart, true) and
        SemanticsMatcher.expectValue(RouteCanvasSemantics.HasEnd, true)

    @Test
    fun `이어진 경로는 선 하나와 출발·도착 점을 그린다`() {
        show(ResultUiStateFactory.route(ResultFixtures.tracking()))

        composeRule.onNodeWithTag(RouteCanvasTestTags.CANVAS).assert(drawn(pieces = 1, breaks = 0))
    }

    @Test
    fun `SIGNAL_LOST 구간은 끊긴 구간으로 그린다`() {
        // 점은 1초 간격이고 5~6초 사이가 신호 끊김이다.
        val tracking = ResultFixtures.tracking(segments = listOf(ResultFixtures.signalLost(0, 5, 6)))
        show(ResultUiStateFactory.route(tracking))

        composeRule.onNodeWithTag(RouteCanvasTestTags.CANVAS).assert(drawn(pieces = 2, breaks = 1))
    }

    @Test
    fun `연속 점 시각 차가 10초를 넘으면 끊긴 구간으로 그린다`() {
        val tracking = ResultFixtures.tracking(route = ResultFixtures.route(count = 20, gapAfter = 9, gapSeconds = 11))
        show(ResultUiStateFactory.route(tracking))

        composeRule.onNodeWithTag(RouteCanvasTestTags.CANVAS).assert(drawn(pieces = 2, breaks = 1))
    }

    @Test
    fun `경로 점이 없으면 경로 없음을 보인다`() {
        show(ResultUiStateFactory.route(ResultFixtures.tracking(route = emptyList())))

        composeRule.onNodeWithTag(RouteCanvasTestTags.EMPTY).assertExists()
        composeRule.onNodeWithText("경로 없음").assertExists()
        composeRule.onNodeWithTag(RouteCanvasTestTags.CANVAS).assertDoesNotExist()
    }
}
