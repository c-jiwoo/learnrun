package com.learnrun.feature.engagement

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.engagement.StreakSummary
import com.learnrun.feature.engagement.home.WeeklyGoalCard
import com.learnrun.feature.engagement.home.WeeklyGoalCardTestTags
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

// T036: 이번 주 목표를 채운 주에만 한 번 띄운다. 연속 기록은 이미 늘어난 값이고, 알림이 켜져 있으면 쉰다는 안내를 붙인다(FR-025, research R17).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class WeeklyGoalCardTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val week = LocalDate.parse("2026-10-19")

    @Test
    fun `목표 달성 주에는 문구와 완료 수를 보이고 처음 그릴 때 한 번 표시를 남긴다`() {
        val shown = mutableListOf<LocalDate>()
        show(summary(pending = true), reminderEnabled = true, onShown = { shown += it })

        composeRule.onNodeWithText("이번 주 목표를 채웠어요").assertIsDisplayed()
        composeRule.onNodeWithText("연속 5주가 됐어요").assertIsDisplayed()
        composeRule.onNodeWithText("이번 주 달리기 알림은 쉬어요").assertIsDisplayed()
        composeRule.onNodeWithText("3/3").assertIsDisplayed()
        composeRule.waitForIdle()
        assertEquals(listOf(week), shown)
    }

    @Test
    fun `알림이 꺼져 있으면 쉰다는 안내를 붙이지 않는다`() {
        show(summary(pending = true), reminderEnabled = false)

        composeRule.onNodeWithText("이번 주 달리기 알림은 쉬어요").assertDoesNotExist()
    }

    @Test
    fun `띄울 차례가 아니면 아무것도 그리지 않는다`() {
        val shown = mutableListOf<LocalDate>()
        show(summary(pending = false), reminderEnabled = true, onShown = { shown += it })

        composeRule.onNodeWithTag(WeeklyGoalCardTestTags.CARD).assertDoesNotExist()
        assertEquals(emptyList<LocalDate>(), shown)
    }

    @Test
    fun `닫기를 누르면 카드를 숨긴다`() {
        val visible = mutableStateOf(true)
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                if (visible.value) {
                    WeeklyGoalCard(summary(pending = true), reminderEnabled = true, onShown = {}, onDismiss = { visible.value = false })
                }
            }
        }

        composeRule.onNodeWithTag(WeeklyGoalCardTestTags.DISMISS).performClick()

        composeRule.onNodeWithTag(WeeklyGoalCardTestTags.CARD).assertDoesNotExist()
    }

    private fun show(
        summary: StreakSummary,
        reminderEnabled: Boolean,
        onShown: (LocalDate) -> Unit = {},
    ) {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                WeeklyGoalCard(summary, reminderEnabled = reminderEnabled, onShown = onShown, onDismiss = {})
            }
        }
    }

    private fun summary(pending: Boolean) =
        StreakSummary(
            currentStreak = 5,
            bestStreak = 5,
            thisWeekCompleted = 3,
            thisWeekFrequency = 3,
            thisWeekStart = week,
            thisWeekSuccess = true,
            goalCardPending = pending,
        )
}
