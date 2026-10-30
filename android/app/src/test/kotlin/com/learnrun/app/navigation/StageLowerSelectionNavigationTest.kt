package com.learnrun.app.navigation

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class StageLowerSelectionNavigationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var navController: NavHostController

    private fun show(reader: FakeTodayRunPlanReader) {
        composeRule.setContent {
            navController = rememberNavController()
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(todayRunPlanReader = reader, navController = navController)
            }
        }
    }

    @Test
    fun `5단계 선택 후 홈으로 돌아와 다시 열면 현재 6단계로 시작한다`() {
        show(FakeTodayRunPlanReader(readyStagePlan(current = 6)))
        openStageStart()
        selectStage(5)
        composeRule.onNodeWithTag("stage_selection_current_stage").assertTextContains("현재 스테이지 6")
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("이번 러닝: 스테이지 5")
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("20분")

        composeRule.runOnUiThread { navController.popBackStack() }
        // 돌아오면 출발을 누른 단계 시트가 그대로 열려 있다. 닫고 홈 섬 이름표에서 현재 단계를 본다.
        // 시트에는 닫기 링크가 없다. 작은 화면에서는 시트가 화면 대부분을 덮으므로 시트의 닫기 동작(바깥 누르기·뒤로 키와 같다)으로 닫는다.
        composeRule.onNodeWithTag("stage_sheet").performSemanticsAction(SemanticsActions.Dismiss)
        composeRule.onNodeWithTag("stage_start_run").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_current_stage").assertTextContains("현재 스테이지 6")
        openStageStart()

        composeRule.onNodeWithTag("stage_selection_maintenance").assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_picker").assertTextContains("스테이지 6", substring = true)
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("이번 러닝: 스테이지 6")
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("22분")
    }

    @Test
    fun `낮은 단계 유지에서 도전을 고르면 현재 다음인 7단계를 표시한다`() {
        show(FakeTodayRunPlanReader(readyStagePlan(current = 6)))
        openStageStart()
        selectStage(5)
        composeRule.onNodeWithTag("stage_selection_challenge").performScrollTo().performClick()

        composeRule.onNodeWithTag("stage_selection_current_stage").assertTextContains("현재 스테이지 6")
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("도전 대상: 스테이지 7")
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("24분")
        composeRule.onNodeWithTag("stage_selection_picker").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_maintenance").performScrollTo().performClick()
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("이번 러닝: 스테이지 6")
    }

    @Test
    fun `선택이 유효한 plan 갱신에는 낮은 단계를 유지하고 새 사다리에서 벗어나면 현재로 복구한다`() {
        val reader = FakeTodayRunPlanReader(readyStagePlan(current = 6))
        show(reader)
        openStageStart()
        selectStage(5)
        composeRule.runOnIdle { reader.publish(readyStagePlan(current = 7)) }
        composeRule.onNodeWithTag("stage_selection_current_stage").assertTextContains("현재 스테이지 7")
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("이번 러닝: 스테이지 5")
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("20분")

        composeRule.runOnIdle { reader.publish(maximumStagePlan()) }
        composeRule.onNodeWithTag("stage_selection_current_stage").assertTextContains("현재 스테이지 60")
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("이번 러닝: 스테이지 60")
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("70분")
        composeRule.onNodeWithTag("stage_selection_invalid").assertDoesNotExist()
        selectStage(31)
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("이번 러닝: 스테이지 31")
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("12분")
        composeRule.onNodeWithTag("stage_selection_reassess").performScrollTo().assertIsDisplayed()
    }

    private fun openStageStart() {
        // 출발은 지금 단계 섬을 눌러 연 단계 시트 안에 있다.
        composeRule.onNodeWithTag("stage_node_current").performClick()
        composeRule.onNodeWithTag("stage_start_run").performClick()
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.STAGE_RUN_START, navController.currentDestination?.route) }
    }

    private fun selectStage(number: Int) {
        composeRule.onNodeWithTag("stage_selection_picker").performScrollTo().performClick()
        composeRule.onNodeWithTag("stage_selection_option_$number").performScrollTo().performClick()
    }
}
