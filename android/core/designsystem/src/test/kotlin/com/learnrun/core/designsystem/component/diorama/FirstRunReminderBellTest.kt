package com.learnrun.core.designsystem.component.diorama

import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 알림 시각 말풍선. text가 null이면(알림이 꺼져 있을 때 등) 말풍선 없이 감싼 내용만 그린다(S15P31E104-627).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class FirstRunReminderBellTest {
    @get:Rule val compose = createComposeRule()

    private fun show(text: String?) {
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                FirstRunReminderBell(text = text) { Text(CONTENT) }
            }
        }
    }

    @Test
    fun `시각이 있으면 말풍선과 내용을 같이 그린다`() {
        show("오전 7:00")

        compose.onNodeWithTag(FIRST_RUN_REMINDER_BELL_TAG, useUnmergedTree = true).assertExists()
        compose.onNodeWithText(CONTENT).assertExists()
    }

    @Test
    fun `시각이 null이면 말풍선 없이 내용만 그린다`() {
        show(null)

        compose.onNodeWithTag(FIRST_RUN_REMINDER_BELL_TAG, useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText(CONTENT).assertExists()
    }

    private companion object {
        const val CONTENT = "러닝 알림을 받을까요?"
    }
}
