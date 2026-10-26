package com.learnrun.feature.engagement

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.engagement.StreakSummary
import com.learnrun.feature.engagement.home.HomeEngagementBar
import com.learnrun.feature.engagement.home.HomeEngagementBarTestTags
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

// T035: 011 상단 "이번 주 {완료}/{빈도}, 연속 {N}주"·최고와 홈 "{N}주 연속"이 같은 값이다. 완료 수는 004 값 그대로다(FR-011).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class StreakDisplayTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `011 상단과 홈이 같은 연속 기록과 004 완료 수를 보인다`() {
        show(summary(current = 4, best = 6, completed = 2, frequency = 3))

        composeRule.onNodeWithTag(EngagementSummaryHeaderTestTags.CURRENT_STREAK).assertTextEquals("4주")
        composeRule.onNodeWithTag(EngagementSummaryHeaderTestTags.BEST_STREAK).assertTextEquals("연속 · 최고 6주")
        composeRule.onNodeWithTag(EngagementSummaryHeaderTestTags.THIS_WEEK).assertTextEquals("2/3")
        composeRule.onNodeWithTag(HomeEngagementBarTestTags.CURRENT_STREAK).assertTextEquals("4주")
    }

    @Test
    fun `빈도를 넘으면 실제 완료 수를 보인다`() {
        show(summary(current = 5, best = 5, completed = 4, frequency = 3))

        composeRule.onNodeWithTag(EngagementSummaryHeaderTestTags.THIS_WEEK).assertTextEquals("4/3")
    }

    @Test
    fun `이번 주 안내가 없으면 빈도 자리에 대시를 둔다`() {
        show(summary(current = 0, best = 0, completed = 0, frequency = null))

        composeRule.onNodeWithTag(EngagementSummaryHeaderTestTags.THIS_WEEK).assertTextEquals("0/-")
        composeRule.onNodeWithTag(HomeEngagementBarTestTags.CURRENT_STREAK).assertTextEquals("0주")
    }

    private fun show(summary: StreakSummary) {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                Column {
                    EngagementSummaryHeader(totalXp = 1_240, streak = summary)
                    HomeEngagementBar(totalXp = 1_240, currentStreak = summary.currentStreak)
                }
            }
        }
    }

    private fun summary(
        current: Int,
        best: Int,
        completed: Int,
        frequency: Int?,
    ) = StreakSummary(
        currentStreak = current,
        bestStreak = best,
        thisWeekCompleted = completed,
        thisWeekFrequency = frequency,
        thisWeekStart = LocalDate.parse("2026-10-19"),
        thisWeekSuccess = frequency != null && completed >= frequency,
        goalCardPending = false,
    )
}
