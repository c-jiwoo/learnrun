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
import androidx.compose.ui.test.onNodeWithText
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import com.learnrun.app.R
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
    private var discarded by mutableStateOf(false)
    private var restTimeout = false
    private lateinit var navController: NavHostController

    private fun setShell() {
        composeRule.setContent {
            navController = rememberNavController()
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(
                    hasValidMeasurement = true,
                    navController = navController,
                    runScreen = { onFinished, onDiscarded, _ ->
                        Text("달리기", modifier = Modifier.testTag(RUN))
                        finishedRunId?.let { LaunchedEffect(it) { onFinished(it) } }
                        if (discarded) LaunchedEffect(Unit) { onDiscarded(restTimeout) }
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
            // 결과 화면에서 뒤로 가면 달리기 화면이 아니라 홈으로 간다.
            assertFalse(navController.currentBackStack.value.any { it.destination.route == LearnRunRoutes.RUN })
        }
    }

    // 019 QA 하단 탭 없는 화면 표: 달리는 중에는 화면 안 일시정지·종료로만 나간다(S15P31E104-612).
    @Test
    fun `달리는 중 시스템 뒤로가기를 눌러도 달리기 화면에 머물고 안내만 띄운다`() {
        setShell()
        composeRule.runOnIdle { runRequested = true }
        composeRule.onNodeWithTag(RUN).assertIsDisplayed()

        repeat(2) { composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() } }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(RUN).assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.RUN, navController.currentDestination?.route) }
        composeRule.onNodeWithText(composeRule.activity.getString(R.string.run_back_blocked)).assertIsDisplayed()
    }

    @Test
    fun `뒤로가기를 막아도 워밍업 3분 미만으로 버린 달리기는 홈으로 돌아간다`() {
        setShell()
        composeRule.runOnIdle { runRequested = true }
        composeRule.onNodeWithTag(RUN).assertIsDisplayed()

        composeRule.runOnIdle { discarded = true }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(RUN).assertDoesNotExist()
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.STAGE, navController.currentDestination?.route) }
        // 달리기 화면 scope로 띄우면 홈으로 가며 취소돼 바로 사라졌다. 홈에서도 안내가 남아 있다(2026-11-16).
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.onNodeWithText(composeRule.activity.getString(R.string.run_discarded_short)).assertIsDisplayed()
    }

    @Test
    fun `버티기에서 30초 넘게 멈춰 끝난 3분 미만 달리기는 멈춰 끝났다고 홈에서 알린다`() {
        setShell()
        restTimeout = true
        composeRule.runOnIdle { runRequested = true }
        composeRule.onNodeWithTag(RUN).assertIsDisplayed()

        composeRule.runOnIdle { discarded = true }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(RUN).assertDoesNotExist()
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.onNodeWithText(composeRule.activity.getString(R.string.run_discarded_short_rest_timeout)).assertIsDisplayed()
        composeRule.onNodeWithText(composeRule.activity.getString(R.string.run_discarded_short)).assertDoesNotExist()
    }

    private companion object {
        const val RUN = "test_run_screen"
    }
}
