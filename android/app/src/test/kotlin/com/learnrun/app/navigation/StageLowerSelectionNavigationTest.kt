package com.learnrun.app.navigation

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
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
    fun `홈에서 5단계를 골라 열면 5단계로, 지금 단계로 다시 열면 현재 6단계로 시작한다`() {
        show(FakeTodayRunPlanReader(readyStagePlan(current = 6)))
        openLowerStart()
        composeRule.onNodeWithTag("stage_selection_current_stage").assertTextContains("현재 스테이지 6")
        composeRule.onNodeWithTag("stage_selection_stage").assertTextContains("스테이지 5", substring = true)
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("이번 러닝: 스테이지 5")
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("20분")
        // 시작 화면에는 스테이지를 바꾸는 조작이 없다.
        composeRule.onNodeWithTag("stage_selection_picker").assertDoesNotExist()

        composeRule.runOnUiThread { navController.popBackStack() }
        // 돌아오면 출발을 누른 단계 시트가 그대로 열려 있다. 닫고 홈 섬 이름표에서 현재 단계를 본다.
        // 시트에는 닫기 링크가 없다. 작은 화면에서는 시트가 화면 대부분을 덮으므로 시트의 닫기 동작(바깥 누르기·뒤로 키와 같다)으로 닫는다.
        composeRule.onNodeWithTag("stage_sheet").performSemanticsAction(SemanticsActions.Dismiss)
        composeRule.onNodeWithTag("stage_start_run").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_current_stage").assertTextContains("현재 스테이지 6")
        openStageStart()

        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("이번 러닝", substring = true)
        composeRule.onNodeWithTag("stage_selection_stage").assertTextContains("스테이지 6", substring = true)
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("이번 러닝: 스테이지 6")
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("22분")
    }

    @Test
    fun `낮은 단계 유지에서는 기록 도전을 고르지 않고 홈에서 고르라는 안내만 보인다`() {
        show(FakeTodayRunPlanReader(readyStagePlan(current = 6)))
        openLowerStart()

        composeRule.onNodeWithTag("stage_selection_current_stage").assertTextContains("현재 스테이지 6")
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("이번 러닝: 스테이지 5")
        composeRule.onNodeWithTag("stage_selection_challenge").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_challenge_hint").performScrollTo().assertIsDisplayed()
        // 목표는 달리는 시간·목표 페이스·예상 거리로 나뉘어 보인다.
        composeRule.onNodeWithTag("stage_selection_pace").assertTextContains("5'45\" ~ 6'15\" /km", substring = true)
        composeRule.onNodeWithTag("stage_selection_expected").assertTextContains("약 3.2~3.5km")
    }

    @Test
    fun `선택이 유효한 plan 갱신에는 낮은 단계를 유지하고 새 사다리에서 벗어나면 현재로 복구한다`() {
        val reader = FakeTodayRunPlanReader(readyStagePlan(current = 6))
        show(reader)
        openLowerStart()
        composeRule.runOnIdle { reader.publish(readyStagePlan(current = 7)) }
        composeRule.onNodeWithTag("stage_selection_current_stage").assertTextContains("현재 스테이지 7")
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("이번 러닝: 스테이지 5")
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("20분")

        composeRule.runOnIdle { reader.publish(maximumStagePlan()) }
        composeRule.onNodeWithTag("stage_selection_current_stage").assertTextContains("현재 스테이지 60")
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("이번 러닝: 스테이지 60")
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("70분")
        composeRule.onNodeWithTag("stage_selection_invalid").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_reassess").performScrollTo().assertIsDisplayed()
    }

    private fun openStageStart() {
        // 출발은 지금 단계 섬을 눌러 연 단계 시트 안에 있다.
        composeRule.onNodeWithTag("stage_node_current").performClick()
        composeRule.onNodeWithTag("stage_start_run").performClick()
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.STAGE_RUN_START, navController.currentDestination?.route) }
    }

    /** 지난 단계(현재 - 1) 섬 시트에서 출발한다. 스테이지는 홈에서만 고른다(2026-11-06). */
    private fun openLowerStart() {
        composeRule.onNodeWithTag("stage_node_previous").performClick()
        composeRule.onNodeWithTag("stage_start_run").performClick()
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.STAGE_RUN_START, navController.currentDestination?.route) }
    }
}
