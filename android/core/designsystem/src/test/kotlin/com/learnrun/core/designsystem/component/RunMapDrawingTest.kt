package com.learnrun.core.designsystem.component

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 017 T015: RunMap의 점·방향·정확도 원·말풍선 그리기를 공용 함수로 옮겨도(T026) 그림이 같아야 한다.
 * 스크린샷 테스트가 없어 상태별 그림의 픽셀 해시를 옮기기 전에 잡아 두고 옮긴 뒤 비교한다.
 * 그림을 일부러 바꾸면 이 값도 다시 잡는다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RunMapDrawingTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private class Case(
        val dot: RunMapDot,
        val meters: Int = 1_540,
        val tag: String? = "지금 12:06",
        val kilometerPaces: List<String> = emptyList(),
        val tagPlacement: RunMapTagPlacement = RunMapTagPlacement.ABOVE,
    )

    @Test
    fun `상태별 지금 위치 표시와 말풍선 그림이 공용 함수로 옮기기 전과 같다`() {
        val cases =
            listOf(
                Case(RunMapDot.RUN),
                Case(RunMapDot.WEAK),
                Case(RunMapDot.LOST, tag = "12:06에서 멈춤"),
                Case(RunMapDot.PAUSE),
                Case(RunMapDot.GOAL, tag = "목표 22:00"),
                Case(RunMapDot.SEARCH, meters = 0),
                Case(RunMapDot.PIN, meters = 0, tag = "나"),
                Case(
                    RunMapDot.RUN,
                    meters = 2_100,
                    kilometerPaces = listOf("7'49\"", "7'53\""),
                    tagPlacement = RunMapTagPlacement.UPPER_LEFT,
                ),
            )
        var current by mutableStateOf(cases.first())
        compose.setContent {
            LearnRunTheme {
                val case = current
                RunMap(
                    meters = case.meters,
                    dot = case.dot,
                    contentDescription = "지도",
                    tag = case.tag,
                    kilometerPaces = case.kilometerPaces,
                    tagPlacement = case.tagPlacement,
                    fade = false,
                    modifier = Modifier.size(360.dp, 240.dp).testTag("map"),
                )
            }
        }

        val hashes =
            cases.map { case ->
                current = case
                compose.waitForIdle()
                val image = compose.onNodeWithTag("map").captureToImage().toPixelMap()
                var hash = 17
                for (y in 0 until image.height) {
                    for (x in 0 until image.width) hash = 31 * hash + image[x, y].hashCode()
                }
                hash
            }

        assertEquals(EXPECTED, hashes)
    }

    private companion object {
        val EXPECTED = listOf(781313763, 505671927, -2061620455, 1358511916, 158174175, -1394316900, 1732381013, -952031929)
    }
}
