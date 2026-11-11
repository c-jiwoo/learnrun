package com.learnrun.core.designsystem.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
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

/** 시트는 손잡이 쪽을 끌어내리면 닫고, 조금만 끌다 놓으면 닫지 않는다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class LearnRunSheetDragTest {
    @get:Rule val compose = createComposeRule()

    private fun show(onDismiss: () -> Unit) {
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                Box(Modifier.fillMaxSize()) {
                    LearnRunSheet(visible = true, onDismissRequest = onDismiss, modifier = Modifier.testTag("sheet")) {
                        Text("내용", modifier = Modifier.height(300.dp))
                    }
                }
            }
        }
        compose.waitForIdle()
    }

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
}
