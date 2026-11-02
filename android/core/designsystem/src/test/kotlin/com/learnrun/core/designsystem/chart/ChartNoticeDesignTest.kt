package com.learnrun.core.designsystem.chart

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChartNoticeDesignTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `large type on narrow screen keeps description and accessible close inside the card`() {
        var closed = false
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                LearnRunTheme {
                    Box(Modifier.width(280.dp)) {
                        ChartInterruptionCallout(
                            false,
                            "3:49 – 4:03 · 14초",
                            "점선은 측정값 없이 이은 선이에요",
                            { closed = true },
                            modifier = Modifier.testTag("notice"),
                            closeModifier = Modifier.testTag("close"),
                        )
                    }
                }
            }
        }
        val card = compose.onNodeWithTag("notice", true).fetchSemanticsNode().boundsInRoot
        val detail = compose.onNodeWithText("점선은 측정값 없이 이은 선이에요", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val close = compose.onNodeWithTag("close", true).fetchSemanticsNode().boundsInRoot
        assertTrue(detail.left >= card.left && detail.right <= card.right)
        assertTrue(detail.top >= card.top && detail.bottom <= card.bottom)
        assertTrue(close.width >= 48 && close.height >= 48)
        compose.onNodeWithTag("close", true).performClick()
        compose.runOnIdle { assertTrue(closed) }
    }

    @Test fun `notice stays at selected graph center regardless of layout direction`() {
        for (direction in listOf(LayoutDirection.Ltr, LayoutDirection.Rtl)) {
            for (top in listOf(100, 400, 600)) {
                val anchor = IntRect(0, top, 320, top + 150)
                val pos = NoticePosition(IntOffset(180, 75), 12).calculatePosition(anchor, IntSize(320, 1000), direction, IntSize(240, 100))
                assertEquals(IntOffset(60, top + 25), pos)
                assertEquals(anchor.left + 180, pos.x + 120)
                assertEquals(anchor.top + 75, pos.y + 50)
            }
        }
    }

    @Test fun `실제 안내는 점선 연결 여부와 공백 위치에 맞는 문구를 표시한다`() {
        val linked = ChartInterruption(20.0, 40.0, ChartInterruptionKind.MISSING, ChartPoint(20.0, 2.0), ChartPoint(40.0, 3.0))
        val cases =
            listOf(
                Triple(linked, "점선은 측정값 없이 이은 선이에요", true),
                Triple(
                    ChartInterruption(0.0, 20.0, ChartInterruptionKind.MISSING, gapPosition = ChartGapPosition.LEADING),
                    "첫 측정값이 나오기 전이에요",
                    false,
                ),
                Triple(
                    ChartInterruption(40.0, 60.0, ChartInterruptionKind.MISSING, gapPosition = ChartGapPosition.TRAILING),
                    "마지막 측정값 이후 기록이 없는 구간이에요.",
                    false,
                ),
                Triple(ChartInterruption(20.0, 25.0, ChartInterruptionKind.MISSING), "측정값이 없어 선을 잇지 않은 구간이에요", false),
                Triple(linked.copy(bridgeEnd = null, gapPosition = ChartGapPosition.TRAILING), "마지막 측정값 이후 기록이 없는 구간이에요.", false),
                Triple(linked.copy(bridgeStart = ChartPoint(20.0, null)), "측정값이 없어 선을 잇지 않은 구간이에요", false),
                Triple(linked.copy(bridgeEnd = linked.bridgeStart), "측정값이 없어 선을 잇지 않은 구간이에요", false),
                Triple(ChartInterruption(25.0, 35.0, ChartInterruptionKind.PAUSED), "멈춘 구간은 선을 잇지 않아요", false),
                Triple(ChartInterruption(0.0, 60.0, ChartInterruptionKind.MISSING), "측정값이 없어 선을 잇지 않은 구간이에요", false),
            )
        val selected = mutableStateOf(linked)
        val cursor = ChartCursorState(30.0).apply { activeKey = "pace" }
        compose.setContent {
            LearnRunTheme {
                Box(Modifier.size(320.dp, 200.dp)) {
                    SelectedChartNotice(
                        SyncedMetricChart("pace", "페이스", emptyList(), "페이스", interruptions = listOf(selected.value), valueAt = { null }),
                        cursor,
                        ChartPlot(Rect(0f, 0f, 300f, 160f), ChartRange(0.0, 60.0), ChartRange(0.0, 4.0)),
                        { it.toInt().toString() },
                    )
                }
            }
        }
        cases.forEach { (interruption, expected, drawBridge) ->
            compose.runOnIdle {
                selected.value = interruption
                cursor.select((interruption.start + interruption.end) / 2, "pace")
            }
            compose.onNodeWithText(expected, useUnmergedTree = true).assertExists()
            assertEquals(drawBridge, interruption.canDrawBridge)
            if (!drawBridge) compose.onNodeWithText("점선은 측정값 없이 이은 선이에요", useUnmergedTree = true).assertDoesNotExist()
        }
    }
}
