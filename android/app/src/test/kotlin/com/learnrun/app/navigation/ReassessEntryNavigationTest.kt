package com.learnrun.app.navigation

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.compose.rememberNavController
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.assessment.AssessmentRoutes
import com.learnrun.feature.records.navigation.RecordsDestinations
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 003 T058: 실력 측정 진입(assessment/reassess)은 005 측정 모드 시작 화면으로 이어 간다(FR-018).
// 기록 탭에는 실력 측정 버튼이 없다(011 DEC-011-12). 스테이지 탭과 설정의 운동 목표 카드에서 들어간다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class ReassessEntryNavigationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var currentRoute: () -> String? = { null }
    private var navigate: (String) -> Unit = {}

    private fun setShell() {
        val reader = FakeTodayRunPlanReader(readyStagePlan())
        composeRule.setContent {
            val navController = rememberNavController()
            currentRoute = { navController.currentDestination?.route }
            navigate = { navController.navigate(it) }
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(
                    todayRunPlanReader = reader,
                    navController = navController,
                )
            }
        }
    }

    // 설정 목록에는 실력 측정 행이 없다. 설정에서는 운동 목표 화면 안의 카드로만 들어간다(GoalSettingsScreenTest가 카드를 확인한다).
    @Test
    fun `설정 목록에는 실력 측정 행이 없다`() {
        setShell()

        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.SETTINGS)).performClick()

        composeRule.onNodeWithText("실력 측정").assertDoesNotExist()
    }

    @Test
    fun `나의 기록에는 실력 측정 버튼이 없다`() {
        setShell()

        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.RECORDS)).performClick()

        composeRule.onNodeWithText("실력 측정").assertDoesNotExist()
    }

    @Test
    fun `실력 측정 진입은 측정 모드 시작 화면으로 간다`() {
        setShell()

        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.RECORDS)).performClick()
        composeRule.runOnIdle { navigate(AssessmentRoutes.REASSESS) }
        composeRule.waitForIdle()

        assertEquals(LearnRunRoutes.REASSESSMENT_START, currentRoute())
        composeRule.onNodeWithTag("run_start_assessment_reassessment").assertIsDisplayed()
    }

    @Test
    fun `측정 모드 시작 화면에서 뒤로 가면 실력 측정 진입을 거치지 않고 나의 기록으로 돌아간다`() {
        setShell()

        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.RECORDS)).performClick()
        composeRule.runOnIdle { navigate(AssessmentRoutes.REASSESS) }
        composeRule.waitForIdle()
        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()

        assertEquals(RecordsDestinations.LIST, currentRoute())
    }
}
