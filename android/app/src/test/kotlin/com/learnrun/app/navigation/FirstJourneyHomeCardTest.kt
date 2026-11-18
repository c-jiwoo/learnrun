package com.learnrun.app.navigation

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.compose.rememberNavController
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.stage.home.HomeProgress
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** S15P31E104-653: 첫 여정 홈은 안내 카드·복원 아이콘 없이 기존 스테이지 시트에서 출발한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class, qualifiers = "w411dp-h891dp")
class FirstJourneyHomeCardTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun show(progress: HomeProgress) {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(
                    hasValidMeasurement = false,
                    todayRunPlanReader = FakeTodayRunPlanReader(readyStagePlan(completedRuns = 0, current = 1)),
                    navController = rememberNavController(),
                    homeProgress = { progress },
                )
            }
        }
    }

    @Test
    fun `새 계정의 첫 여정 홈은 안내 카드와 복원 아이콘 없이 러닝을 준비한다`() {
        show(HomeProgress(xp = 10, streakWeeks = 0))

        composeRule.onNodeWithTag("stage_home_card").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_home_card_toggle").assertDoesNotExist()
        composeRule.onNodeWithText("여정이 시작됐어요").assertDoesNotExist()
        composeRule.onNodeWithText("연속 1주", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("연속 5주", substring = true).assertDoesNotExist()
        composeRule.onNodeWithTag("stage_node_current").performClick()
        composeRule.onNodeWithTag("stage_start_run").assertExists()
    }
}
