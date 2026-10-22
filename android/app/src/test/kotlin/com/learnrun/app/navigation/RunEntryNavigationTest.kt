package com.learnrun.app.navigation

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.report.navigation.ReportEntry
import com.learnrun.feature.report.navigation.ReportRoutes
import com.learnrun.feature.report.navigation.ReportTestTags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 006 달리기 화면 진입: 진행 중 달리기가 있을 때만 달리기 화면으로 보내고, 없어지면 빠져나온다(FR-004·FR-005).
// 끝나면 009 결과 route(report/{runId}?entry=FINISH)로 간다(009 T016).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class RunEntryNavigationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var runRequested by mutableStateOf(false)
    private var openRunSignal by mutableIntStateOf(0)

    private var finishedRunId by mutableStateOf<String?>(null)
    private lateinit var navController: NavHostController

    private fun setShell() {
        composeRule.setContent {
            navController = rememberNavController()
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(
                    hasValidMeasurement = true,
                    navController = navController,
                    runScreen = { onFinished ->
                        Text("달리기", modifier = Modifier.testTag(RUN))
                        finishedRunId?.let { LaunchedEffect(it) { onFinished(it) } }
                    },
                    runRequested = runRequested,
                    openRunSignal = openRunSignal,
                )
            }
        }
    }

    @Test
    fun `진행 중 달리기가 없으면 알림 진입 신호가 와도 달리기 화면으로 가지 않는다`() {
        setShell()
        composeRule.runOnIdle { openRunSignal = 1 }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(RUN).assertDoesNotExist()
        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.STAGE)).assertIsDisplayed()
    }

    @Test
    fun `달리기가 생기면 달리기 화면으로 가고 끝나면 빠져나온다`() {
        setShell()
        composeRule.runOnIdle { runRequested = true }
        composeRule.onNodeWithTag(RUN).assertIsDisplayed()

        composeRule.runOnIdle { runRequested = false }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(RUN).assertDoesNotExist()
        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.STAGE)).assertIsDisplayed()
    }

    @Test
    fun `달리기가 끝나면 009 결과 route로 종료 진입을 넘긴다`() {
        setShell()
        composeRule.runOnIdle { runRequested = true }
        composeRule.onNodeWithTag(RUN).assertIsDisplayed()

        // 006은 결과로 보낸 뒤 진행 중 달리기를 지운다.
        composeRule.runOnIdle { finishedRunId = "run-9" }
        composeRule.waitForIdle()
        composeRule.runOnIdle { runRequested = false }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(RUN).assertDoesNotExist()
        composeRule.onNodeWithTag(ReportTestTags.RESULT_PLACEHOLDER).assertIsDisplayed()
        composeRule.runOnIdle {
            val entry = navController.currentBackStackEntry!!
            assertEquals(ReportRoutes.RESULT, entry.destination.route)
            assertEquals("run-9", entry.arguments?.getString(ReportRoutes.RUN_ID))
            assertEquals(ReportEntry.FINISH.name, entry.arguments?.getString(ReportRoutes.ENTRY))
            // 결과 화면에서 뒤로 가면 달리기 화면이 아니라 홈으로 간다.
            assertFalse(navController.currentBackStack.value.any { it.destination.route == LearnRunRoutes.RUN })
        }
    }

    private companion object {
        const val RUN = "test_run_screen"
    }
}
