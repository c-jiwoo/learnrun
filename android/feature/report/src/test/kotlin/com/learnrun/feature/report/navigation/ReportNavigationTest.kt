package com.learnrun.feature.report.navigation

import androidx.activity.ComponentActivity
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// T016: 결과 화면 route report/{runId}(FR-037). 실제 화면은 U1 T045가 붙인다. 진입 경로 인자는 2026-11-06에 뺐다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class ReportNavigationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var navController: NavHostController
    private val opened = mutableListOf<String>()

    private fun setGraph(withScreen: Boolean) {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                navController = rememberNavController()
                NavHost(navController = navController, startDestination = START) {
                    composable(START) {}
                    if (withScreen) {
                        reportGraph(resultScreen = { runId -> LaunchedEffect(runId) { opened += runId } })
                    } else {
                        reportGraph()
                    }
                }
            }
        }
    }

    private fun open(route: String) {
        composeRule.runOnIdle { navController.navigate(route) }
        composeRule.waitForIdle()
    }

    @Test
    fun `route 문자열은 report·runId 형식이다`() {
        assertEquals("report/{runId}", ReportRoutes.RESULT)
        assertEquals("report/run-1", ReportRoutes.result("run-1"))
    }

    @Test
    fun `runId를 화면에 넘긴다`() {
        setGraph(withScreen = true)

        open(ReportRoutes.result("run-1"))
        open("report/run-2")

        assertEquals(listOf("run-1", "run-2"), opened)
    }

    @Test
    fun `화면을 넘기지 않으면 결과 자리 표시 화면을 그린다`() {
        setGraph(withScreen = false)

        open(ReportRoutes.result("run-1"))

        composeRule.onNodeWithTag(ReportTestTags.RESULT_PLACEHOLDER).assertIsDisplayed()
        composeRule.onNodeWithText("러닝 결과").assertIsDisplayed()
    }

    @Test
    fun `지표 그래프 route는 결과 화면과 따로 runId를 넘긴다`() {
        val metrics = mutableListOf<String>()
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                navController = rememberNavController()
                NavHost(navController = navController, startDestination = START) {
                    composable(START) {}
                    reportGraph(
                        resultScreen = { runId -> LaunchedEffect(runId) { opened += runId } },
                        metricsScreen = { runId -> LaunchedEffect(runId) { metrics += runId } },
                    )
                }
            }
        }
        assertEquals("report/{runId}/metrics", ReportRoutes.METRICS)

        open(ReportRoutes.metrics("run-1"))

        assertEquals(listOf("run-1"), metrics)
        assertEquals(emptyList<String>(), opened)
    }

    private companion object {
        const val START = "start"
    }
}
