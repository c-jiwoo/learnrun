package com.learnrun.feature.tracking.ui.map

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.component.LiveRouteCameraMode
import com.learnrun.core.designsystem.component.RunMapDot
import com.learnrun.core.designsystem.component.RunMapTagPlacement
import com.learnrun.core.designsystem.route.LiveRouteCurrentMark
import com.learnrun.core.designsystem.route.LiveRouteMapData
import com.learnrun.core.designsystem.route.LiveRoutePiece
import com.learnrun.core.designsystem.route.LiveRouteSpan
import com.learnrun.core.designsystem.route.RouteCoordinate
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 017 T028: 지도 진입점은 받은 경로·점 상태·말풍선·여백을 카카오맵 렌더러에 그대로 넘기고, 넘기는 값에 좌표를 드러내지 않는다(contracts 3절).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class LiveRouteMapTest {
    @get:Rule
    val compose = createComposeRule()

    private val points = (0..3).map { RouteCoordinate(37.123456 + it * 0.0001, 127.654321) }
    private val args =
        LiveRouteMapArgs(
            route =
                LiveRouteMapData(
                    pieces = listOf(LiveRoutePiece(points, listOf(LiveRouteSpan(0, 3, null, false)))),
                    kilometers = emptyList(),
                    current = LiveRouteCurrentMark(points.last(), 5.0, 90.0),
                ),
            dot = RunMapDot.WEAK,
            tag = "지금 12:06",
            contentDescription = "지도. 지금까지 0.4km",
            mode = LiveRouteCameraMode.FIT_ALL,
            padTop = 86.dp,
            padBottom = 324.dp,
            padSide = 40.dp,
            kilometerPaces = listOf("7'49\""),
            tagPlacement = RunMapTagPlacement.UPPER_LEFT,
            showHeading = false,
            gesturesEnabled = true,
        )

    @Test
    fun `카카오맵을 쓸 수 있으면 받은 값을 그대로 렌더러에 넘긴다`() {
        var received: LiveRouteMapArgs? = null
        compose.setContent {
            LearnRunTheme {
                LiveRouteMap(
                    args = args,
                    kakao = { a, _, _, modifier ->
                        received = a
                        Box(modifier)
                    },
                    mapFailed = false,
                    onMapError = {},
                    modifier = Modifier.size(360.dp, 240.dp),
                )
            }
        }

        compose.onNodeWithTag(LiveRouteMapTestTags.KAKAO).assertExists()
        compose.onNodeWithTag(LiveRouteMapTestTags.TRACK).assertDoesNotExist()
        assertEquals(args, received)
    }

    @Test
    fun `넘기는 값과 경로의 toString에 좌표가 나오지 않는다`() {
        listOf(args.toString(), args.route.toString()).forEach { text ->
            assertFalse(text, text.contains("37.12"))
            assertFalse(text, text.contains("127.65"))
        }
    }
}
