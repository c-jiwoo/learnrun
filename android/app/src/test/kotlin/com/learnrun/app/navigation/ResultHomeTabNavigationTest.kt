package com.learnrun.app.navigation

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.report.navigation.ReportRoutes
import com.learnrun.feature.report.navigation.ReportTestTags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 009 결과 화면에서 하단 "홈" 탭을 누르면 스테이지 홈으로 간다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class ResultHomeTabNavigationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var runRequested by mutableStateOf(false)
    private var finishedRunId by mutableStateOf<String?>(null)
    private lateinit var navController: NavHostController

    private fun showResultAfterRun() {
        composeRule.setContent {
            navController = rememberNavController()
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(
                    hasValidMeasurement = true,
                    navController = navController,
                    runScreen = { onFinished, _, _ ->
                        Text("달리기", modifier = Modifier.testTag(RUN))
                        finishedRunId?.let { LaunchedEffect(it) { onFinished(it) } }
                    },
                    runRequested = runRequested,
                )
            }
        }
        composeRule.runOnIdle { runRequested = true }
        composeRule.onNodeWithTag(RUN).assertIsDisplayed()
        composeRule.runOnIdle { finishedRunId = "run-9" }
        composeRule.waitForIdle()
        composeRule.runOnIdle { runRequested = false }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ReportTestTags.RESULT_PLACEHOLDER).assertIsDisplayed()
    }

    @Test
    fun `결과 화면에서 홈 탭을 누르면 스테이지 홈으로 간다`() {
        showResultAfterRun()

        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.STAGE)).performClick()
        composeRule.waitForIdle()

        composeRule.runOnIdle { assertEquals(LearnRunRoutes.STAGE, navController.currentDestination?.route) }
        composeRule.onNodeWithTag(ReportTestTags.RESULT_PLACEHOLDER).assertDoesNotExist()
    }

    @Test
    fun `결과 화면에서 기록 탭에 갔다가 홈 탭을 눌러도 스테이지 홈으로 간다`() {
        showResultAfterRun()

        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.RECORDS)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.STAGE)).performClick()
        composeRule.waitForIdle()

        composeRule.runOnIdle {
            assertEquals(LearnRunRoutes.STAGE, navController.currentDestination?.route)
            assertFalse(navController.currentBackStack.value.any { it.destination.route == ReportRoutes.RESULT })
        }
    }

    private companion object {
        const val RUN = "test_run_screen"
    }
}
