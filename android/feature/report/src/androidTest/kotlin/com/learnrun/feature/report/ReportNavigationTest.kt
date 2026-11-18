package com.learnrun.feature.report

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.report.navigation.ReportExitRoutes
import com.learnrun.feature.report.navigation.ReportRoutes
import com.learnrun.feature.report.navigation.closeReport
import com.learnrun.feature.report.navigation.reportGraph
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// T030: FR-037 닫기. 종료 직후 → 스테이지(뒤로 가기로 결과 재진입 없음), 측정 기록 → 003 결과 route. 011 상세는 결과 화면을 다시 열지 않는다(2026-11-06).
// 에뮬레이터가 없는 환경에서는 같은 시나리오를 JVM 테스트 navigation/ReportCloseTest로 확인한다.
@RunWith(AndroidJUnit4::class)
class ReportNavigationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var navController: NavHostController
    private val routes = ReportExitRoutes(stage = STAGE, assessmentResult = { "assessment/result/$it" })

    private fun setGraph() {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                navController = rememberNavController()
                NavHost(navController = navController, startDestination = STAGE) {
                    composable(STAGE) {}
                    composable(RUN) {}
                    composable(ASSESSMENT_RESULT) {}
                    reportGraph(resultScreen = {})
                }
            }
        }
    }

    private fun go(block: NavHostController.() -> Unit) {
        composeRule.runOnIdle { navController.block() }
        composeRule.waitForIdle()
    }

    private fun currentRoute(): String? = navController.currentBackStackEntry?.destination?.route

    private fun reportInStack(): Boolean = runCatching { navController.getBackStackEntry(ReportRoutes.RESULT) }.isSuccess

    private fun finishRun() =
        go {
            navigate(RUN)
            navigate(ReportRoutes.result(RUN_ID)) { popUpTo(RUN) { inclusive = true } }
        }

    @Test
    fun finishCloseGoesToStageWithoutResultInBackStack() {
        setGraph()
        finishRun()

        go { closeReport(RUN_ID, isAssessment = false, routes = routes) }

        assertEquals(STAGE, currentRoute())
        assertFalse(reportInStack())
        assertNull(navController.previousBackStackEntry)
    }

    @Test
    fun aloneCloseGoesToStage() {
        setGraph()
        go { navigate(ReportRoutes.result(RUN_ID)) { popUpTo(graph.id) { inclusive = true } } }

        go { closeReport(RUN_ID, isAssessment = false, routes = routes) }

        assertEquals(STAGE, currentRoute())
        assertFalse(reportInStack())
        assertNull(navController.previousBackStackEntry)
    }

    @Test
    fun assessmentCloseOpensAssessmentResult() {
        setGraph()
        finishRun()

        go { closeReport(RUN_ID, isAssessment = true, routes = routes) }

        assertEquals(ASSESSMENT_RESULT, currentRoute())
        assertEquals(RUN_ID, navController.currentBackStackEntry?.arguments?.getString("runId"))
        assertFalse(reportInStack())
    }

    private companion object {
        const val RUN_ID = "run-1"
        const val STAGE = "stage"
        const val RUN = "run"
        const val ASSESSMENT_RESULT = "assessment/result/{runId}"
    }
}
