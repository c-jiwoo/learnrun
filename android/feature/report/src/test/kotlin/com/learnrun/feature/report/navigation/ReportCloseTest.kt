package com.learnrun.feature.report.navigation

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// T030(JVM): FR-037 닫기. 같은 시나리오를 기기 테스트 androidTest ReportNavigationTest에도 둔다(에뮬레이터가 없어 여기서 확인한다).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class ReportCloseTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var navController: NavHostController

    private fun setGraph() {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                navController = rememberNavController()
                ReportCloseScenario.Graph(navController)
            }
        }
    }

    private fun go(block: NavHostController.() -> Unit) {
        composeRule.runOnIdle { navController.block() }
        composeRule.waitForIdle()
    }

    private fun currentRoute(): String? = navController.currentBackStackEntry?.destination?.route

    private fun reportInStack(): Boolean = runCatching { navController.getBackStackEntry(ReportRoutes.RESULT) }.isSuccess

    @Test
    fun `종료 직후 결과를 닫으면 스테이지 화면이고 뒤로 가기로 결과에 다시 오지 않는다`() {
        setGraph()
        go { ReportCloseScenario.finishRun(this, RUN_ID) }

        go { closeReport(RUN_ID, ReportEntry.FINISH, isAssessment = false, routes = ReportCloseScenario.routes) }

        assertEquals(ReportCloseScenario.STAGE, currentRoute())
        assertFalse(reportInStack())
        assertEquals(null, navController.previousBackStackEntry)
    }

    @Test
    fun `알림으로 바로 연 결과를 닫아도 스테이지 화면으로 간다`() {
        setGraph()
        go { ReportCloseScenario.openFromNotification(this, RUN_ID) }

        go { closeReport(RUN_ID, ReportEntry.NOTIFICATION, isAssessment = false, routes = ReportCloseScenario.routes) }

        assertEquals(ReportCloseScenario.STAGE, currentRoute())
        assertFalse(reportInStack())
        assertEquals(null, navController.previousBackStackEntry)
    }

    @Test
    fun `기록 목록에서 연 결과를 닫으면 들어온 011 상세로 돌아간다`() {
        setGraph()
        go { ReportCloseScenario.openFromRecords(this, RUN_ID) }

        go { closeReport(RUN_ID, ReportEntry.RECORDS, isAssessment = false, routes = ReportCloseScenario.routes) }

        assertEquals(ReportCloseScenario.RECORD_DETAIL, currentRoute())
        assertFalse(reportInStack())
    }

    @Test
    fun `측정 기록은 003 결과 route로 넘기고 결과 화면을 back stack에서 뺀다`() {
        setGraph()
        go { ReportCloseScenario.finishRun(this, RUN_ID) }

        go { closeReport(RUN_ID, ReportEntry.FINISH, isAssessment = true, routes = ReportCloseScenario.routes) }

        assertEquals(ReportCloseScenario.ASSESSMENT_RESULT, currentRoute())
        assertEquals(RUN_ID, navController.currentBackStackEntry?.arguments?.getString("runId"))
        assertFalse(reportInStack())
    }

    @Test
    fun `기록 목록에서 연 측정 기록은 들어온 곳으로 돌아간다`() {
        setGraph()
        go { ReportCloseScenario.openFromRecords(this, RUN_ID) }

        go { closeReport(RUN_ID, ReportEntry.RECORDS, isAssessment = true, routes = ReportCloseScenario.routes) }

        assertEquals(ReportCloseScenario.RECORD_DETAIL, currentRoute())
    }

    @Test
    fun `닫기 목적지는 진입 경로와 측정 여부로 정한다`() {
        assertEquals(ReportExit.Stage, ReportExit.of(ReportEntry.FINISH, isAssessment = false))
        assertEquals(ReportExit.Stage, ReportExit.of(ReportEntry.NOTIFICATION, isAssessment = false))
        assertEquals(ReportExit.Back, ReportExit.of(ReportEntry.RECORDS, isAssessment = false))
        assertEquals(ReportExit.Assessment, ReportExit.of(ReportEntry.FINISH, isAssessment = true))
        assertEquals(ReportExit.Assessment, ReportExit.of(ReportEntry.NOTIFICATION, isAssessment = true))
        assertEquals(ReportExit.Back, ReportExit.of(ReportEntry.RECORDS, isAssessment = true))
    }

    private companion object {
        const val RUN_ID = "run-1"
    }
}

/** JVM·기기 테스트가 같이 쓰는 그래프. app 모듈 route 대신 같은 모양의 문자열을 쓴다. */
internal object ReportCloseScenario {
    const val STAGE = "stage"
    const val RUN = "run"
    const val RECORDS = "records"
    const val RECORD_DETAIL = "records/{runId}"
    const val ASSESSMENT_RESULT = "assessment/result/{runId}"

    val routes = ReportExitRoutes(stage = STAGE, assessmentResult = { "assessment/result/$it" })

    @Composable
    fun Graph(navController: NavHostController) {
        NavHost(navController = navController, startDestination = STAGE) {
            composable(STAGE) {}
            composable(RUN) {}
            composable(RECORDS) {}
            composable(RECORD_DETAIL) {}
            composable(ASSESSMENT_RESULT) {}
            reportGraph(resultScreen = { _, _ -> })
        }
    }

    /** 006 종료: 달리기 화면을 빼고 결과를 연다(LearnRunNavHost와 같다). */
    fun finishRun(
        navController: NavHostController,
        runId: String,
    ) {
        navController.navigate(RUN)
        navController.navigate(ReportRoutes.result(runId, ReportEntry.FINISH)) { popUpTo(RUN) { inclusive = true } }
    }

    /** 결과 알림으로 앱을 열어 결과만 있는 back stack. */
    fun openFromNotification(
        navController: NavHostController,
        runId: String,
    ) {
        navController.navigate(ReportRoutes.result(runId, ReportEntry.NOTIFICATION)) {
            popUpTo(navController.graph.id) { inclusive = true }
        }
    }

    /** 011 기록 목록 → 상세 → 결과. */
    fun openFromRecords(
        navController: NavHostController,
        runId: String,
    ) {
        navController.navigate(RECORDS)
        navController.navigate("records/$runId")
        navController.navigate(ReportRoutes.result(runId, ReportEntry.RECORDS))
    }
}
