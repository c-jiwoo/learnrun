package com.learnrun.core.designsystem.component

import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 017 T051: 카카오맵·대체 화면이 같이 쓰는 1km 말풍선. 페이스가 없어도 자리를 지키고, 가까운 표시는 위아래로 비킨다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class RunMapMarkersTest {
    @get:Rule
    val compose = createComposeRule()

    private fun show(
        marks: List<RunMapKilometerMark>,
        bubbles: Boolean = true,
    ) {
        compose.setContent {
            LearnRunTheme {
                RunMapMarkers(
                    dot = RunMapDot.RUN,
                    me = Offset(300f, 200f),
                    headingRadians = null,
                    tag = "지금 18:05",
                    tagPlacement = RunMapTagPlacement.UPPER_LEFT,
                    kilometers = marks,
                    showKilometerBubbles = bubbles,
                    modifier = Modifier.size(390.dp, 400.dp),
                )
            }
        }
    }

    @Test
    fun `페이스가 없는 1km도 말풍선 자리를 지키고 다음 표시의 페이스가 밀리지 않는다`() {
        show(listOf(RunMapKilometerMark(1, Offset(100f, 200f), "-"), RunMapKilometerMark(2, Offset(250f, 120f), "7'53\"")))

        compose.onNodeWithText("1 km").assertExists()
        compose.onNodeWithText("2 km").assertExists()
        compose.onNodeWithText("7'53\"").assertExists()
    }

    @Test
    fun `가까운 1km 표시는 뒤 말풍선을 아래로 내려 겹치지 않는다`() {
        show(listOf(RunMapKilometerMark(1, Offset(150f, 200f), "7'49\""), RunMapKilometerMark(2, Offset(160f, 205f), "7'53\"")))

        val first = compose.onNodeWithText("7'49\"").getUnclippedBoundsInRoot()
        val second = compose.onNodeWithText("7'53\"").getUnclippedBoundsInRoot()
        assertTrue("두 번째 말풍선이 첫 번째보다 아래에 있어야 한다", second.top > first.bottom)
    }

    @Test
    fun `작은 지도처럼 말풍선을 끄면 페이스 글을 띄우지 않는다`() {
        show(listOf(RunMapKilometerMark(1, Offset(150f, 200f), "7'49\"")), bubbles = false)

        compose.onNodeWithText("7'49\"").assertDoesNotExist()
    }
}
