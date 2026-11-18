package com.learnrun.feature.feedback

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.port.FeedbackEmptyReason
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.domain.port.ReportSections
import org.junit.Assert.assertTrue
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

    @Test
    fun `세 칸 결과는 칸 이름과 함께 순서대로 보인다`() {
        val sections = ReportSections("끝까지 완주했어요.", "중간에 페이스가 조금 흔들렸어요.", "다음에도 같은 페이스를 지켜 봐요.")
        val ready = FeedbackView.Ready(emptyList(), false, Instant.EPOCH, false, sections = sections)
        composeRule.setContent { LearnRunTheme(darkTheme = false) { AiFeedbackDetailSection(ready) } }

        val tops =
            listOf("잘한 점", sections.good, "아쉬운 점", sections.shortfall, "다음엔", sections.next)
                .map { composeRule.onNodeWithText(it).getUnclippedBoundsInRoot().top }
        assertTrue(tops.zipWithNext().all { (a, b) -> a < b })
    }

    @Test
    fun `문장형 결과는 칸 이름 없이 문장만 보인다`() {
        val ready = FeedbackView.Ready(listOf("오늘 잘 달렸어요."), false, Instant.EPOCH, false)
        composeRule.setContent { LearnRunTheme(darkTheme = false) { AiFeedbackDetailSection(ready) } }

        composeRule.onNodeWithText("오늘 잘 달렸어요.").assertExists()
        listOf("잘한 점", "아쉬운 점", "다음엔").forEach { composeRule.onNodeWithText(it).assertDoesNotExist() }
    }
}
