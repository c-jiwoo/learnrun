package com.learnrun.app.navigation

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.navigation.compose.rememberNavController
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 홈 안내 카드는 닫지 않고 접는다. 접으면 오른쪽 아래 토글 버튼이 남고, 그 버튼으로 다시 펼친다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class StageHomeCardToggleTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `안내 카드를 접으면 토글 버튼이 남고 버튼을 누르면 다시 펼친다`() {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(
                    hasValidMeasurement = false,
                    todayRunPlanReader = FakeTodayRunPlanReader(readyStagePlan(completedRuns = 0, current = 1)),
                    navController = rememberNavController(),
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("stage_home_card").assertExists()
        composeRule.onNodeWithTag("stage_home_card_toggle").assertDoesNotExist()

        composeRule.onNodeWithContentDescription("안내 접기").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("stage_home_card").assertDoesNotExist()

        composeRule.onNodeWithTag("stage_home_card_toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("stage_home_card").assertExists()
        composeRule.onNodeWithTag("stage_home_card_toggle").assertDoesNotExist()
    }
}
