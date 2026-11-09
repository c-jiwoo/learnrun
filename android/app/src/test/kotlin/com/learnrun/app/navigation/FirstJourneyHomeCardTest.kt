package com.learnrun.app.navigation

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.navigation.compose.rememberNavController
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.stage.home.HomeProgress
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * S15P31E104-497: 첫 측정 직후 홈 안내 카드는 004 테스트용 값이 아니라 012 연속 기록(위 줄과 같은 값)으로 "연속 N주"를 쓴다.
 */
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
    fun `새 계정의 첫 안내 카드는 연속 1주를 약속하고 테스트용 연속 값을 쓰지 않는다`() {
        show(HomeProgress(xp = 10, streakWeeks = 0))

        composeRule.onNodeWithText("연속 1주", substring = true).performScrollTo()
        composeRule.onNodeWithText("연속 5주", substring = true).assertDoesNotExist()
    }
}
