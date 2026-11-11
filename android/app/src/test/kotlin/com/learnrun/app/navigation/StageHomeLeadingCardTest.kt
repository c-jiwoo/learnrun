package com.learnrun.app.navigation

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.navigation.compose.rememberNavController
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 018 T135: 홈 앞 슬롯 카드(첫 측정 배치 요약)는 004 상태 카드보다 위, 012 아래 카드보다 위에 그린다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class StageHomeLeadingCardTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `앞 슬롯 카드는 상태 카드와 아래 카드보다 위에 있다`() {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(
                    hasValidMeasurement = false,
                    todayRunPlanReader = FakeTodayRunPlanReader(readyStagePlan(completedRuns = 0, current = 1)),
                    navController = rememberNavController(),
                    homeLeadingCard = { Text("배치 요약", modifier = Modifier.testTag("leading_card")) },
                    homeBottomCard = { Text("주간 목표", modifier = Modifier.testTag("bottom_card")) },
                )
            }
        }
        composeRule.waitForIdle()
        val leading = composeRule.onNodeWithTag("leading_card").getUnclippedBoundsInRoot().top
        val status = composeRule.onNodeWithTag("stage_home_card").getUnclippedBoundsInRoot().top
        val bottom = composeRule.onNodeWithTag("bottom_card").getUnclippedBoundsInRoot().top
        assertTrue("앞 슬롯 $leading < 상태 카드 $status", leading < status)
        assertTrue("상태 카드 $status < 아래 카드 $bottom", status < bottom)
    }
}
