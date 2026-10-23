package com.learnrun.feature.feedback

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.port.FeedbackEmptyReason
import com.learnrun.core.domain.port.FeedbackView
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

// T035: 기록 상세는 Ready 문장만 보여 주고, 결과 화면 노출 여부와 상관없다. 그 밖의 상태는 자리를 그리지 않는다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class AiFeedbackDetailSectionTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `결과 화면에 띄우지 못한 문장도 상세에서는 보인다`() {
        val ready = FeedbackView.Ready(listOf("오늘 잘 달렸어요.", "다음에도 이 페이스로 가요."), false, Instant.EPOCH, false)
        composeRule.setContent { LearnRunTheme(darkTheme = false) { AiFeedbackDetailSection(ready) } }

        composeRule.onNodeWithText("오늘 잘 달렸어요.").assertExists()
        composeRule.onNodeWithText("다음에도 이 페이스로 가요.").assertExists()
    }

    @Test
    fun `대기·실패·미동의는 자리를 그리지 않는다`() {
        val views = listOf(FeedbackView.Waiting, FeedbackView.Empty(FeedbackEmptyReason.FAILED), FeedbackView.ConsentOff, null)
        composeRule.setContent { LearnRunTheme(darkTheme = false) { views.forEach { AiFeedbackDetailSection(it) } } }

        composeRule.onNodeWithTag(AiFeedbackDetailTestTags.SECTION).assertDoesNotExist()
    }
}
