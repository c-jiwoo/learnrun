package com.learnrun.core.designsystem.chart

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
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
}
