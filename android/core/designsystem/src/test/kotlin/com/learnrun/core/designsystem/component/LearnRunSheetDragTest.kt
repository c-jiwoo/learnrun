package com.learnrun.core.designsystem.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 시트는 끌어내리거나 빠르게 튕기면 닫고, 조금만 끌다 놓거나 닫기를 거절하면 제자리로 돌아온다. 안쪽 스크롤이 맨 위일 때만 이어서 끈다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class LearnRunSheetDragTest {
    @get:Rule val compose = createComposeRule()

    private fun show(
        scrollFrom: Int? = null,
        onDismiss: () -> Unit,
    ) {
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                Box(Modifier.fillMaxSize()) {
                    LearnRunSheet(visible = true, onDismissRequest = onDismiss, modifier = Modifier.testTag("sheet")) {
                        if (scrollFrom == null) {
                            Text("내용", modifier = Modifier.height(300.dp))
                        } else {
                            Column(Modifier.height(300.dp).verticalScroll(rememberScrollState(scrollFrom)).testTag("list")) {
                                Text("긴 내용", modifier = Modifier.height(2_000.dp))
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun sheetTop() = compose.onNodeWithTag("sheet").getBoundsInRoot().top

    @Test
    fun `끝까지 끌어내리면 닫는다`() {
        var dismissed = 0
        show { dismissed++ }
        compose.onNodeWithTag("sheet").performTouchInput { swipeDown(startY = top + 10f, endY = bottom, durationMillis = 400) }
        compose.waitForIdle()
        assertEquals(1, dismissed)
    }

    @Test
    fun `조금만 천천히 끌다 놓으면 닫지 않는다`() {
        var dismissed = 0
        show { dismissed++ }
        compose.onNodeWithTag("sheet").performTouchInput {
            swipeDown(startY = top + 10f, endY = top + 10f + height * 0.1f, durationMillis = 1_000)
        }
        compose.waitForIdle()
        assertEquals(0, dismissed)
    }

    @Test
    fun `짧아도 빠르게 튕기면 닫는다`() {
        var dismissed = 0
        show { dismissed++ }
        compose.onNodeWithTag("sheet").performTouchInput {
            swipeDown(startY = top + 10f, endY = top + 10f + height * 0.1f, durationMillis = 50)
        }
        compose.waitForIdle()
        assertEquals(1, dismissed)
    }

    @Test
    fun `쓰는 쪽이 닫기를 받지 않으면 시트가 제자리로 돌아온다`() {
        var dismissed = 0
        show { dismissed++ }
        val top = sheetTop()
        compose.onNodeWithTag("sheet").performTouchInput { swipeDown(startY = this.top + 10f, endY = bottom, durationMillis = 400) }
        compose.waitForIdle()
        assertEquals(1, dismissed)
        assertEquals(top, sheetTop())
    }

    @Test
    fun `안쪽 스크롤이 맨 위면 이어서 끌어 닫는다`() {
        var dismissed = 0
        show(scrollFrom = 0) { dismissed++ }
        compose.onNodeWithTag("list").performTouchInput { swipeDown(startY = top + 10f, endY = bottom, durationMillis = 400) }
        compose.waitForIdle()
        assertEquals(1, dismissed)
    }

    @Test
    fun `안쪽 스크롤이 중간이면 끌어도 스크롤만 올라가고 닫지 않는다`() {
        var dismissed = 0
        show(scrollFrom = 5_000) { dismissed++ }
        val top = sheetTop()
        compose.onNodeWithTag("list").performTouchInput { swipeDown(startY = this.top + 10f, endY = bottom, durationMillis = 1_000) }
        compose.waitForIdle()
        assertEquals(0, dismissed)
        assertEquals(top, sheetTop())
    }
}
