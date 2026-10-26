package com.learnrun.feature.feedback

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// T048: 동의하지 않은 run의 AI 자리에는 문장 대신 안내 한 줄과 설정(개인정보·동의) 링크를 둔다(spec FR-018). 오류 문구는 없다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class AiFeedbackSlotConsentTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `안내 한 줄과 설정 링크를 보여 주고 링크를 누르면 동의 설정으로 보낸다`() {
        var opened = 0
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) { AiFeedbackConsentNotice(onOpenConsentSettings = { opened++ }) }
        }

        composeRule.onNodeWithTag(AiFeedbackConsentTestTags.NOTICE).assertExists()
        composeRule.onNodeWithText("설정에서 AI 피드백을 켤 수 있어요").assertExists()
        composeRule.onNodeWithText("설정 열기").performClick()

        assertEquals(1, opened)
    }
}
