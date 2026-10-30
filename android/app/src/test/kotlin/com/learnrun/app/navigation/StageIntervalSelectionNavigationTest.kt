package com.learnrun.app.navigation

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
class StageIntervalSelectionNavigationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var navController: NavHostController

    @Test
    fun `인터벌의 낮은 단계와 취소를 표시하고 도전은 현재 다음 단계를 사용한다`() {
        show(FakeTodayRunPlanReader(readyStagePlan(current = 6)))
        openStageStart()
        composeRule.onNodeWithTag("stage_selection_interval").assertIsOff()
        toggleInterval(checked = true)
        selectStage(5)
        composeRule.onNodeWithTag("stage_selection_interval").assertIsOn()
        composeRule.onNodeWithTag("stage_selection_maintenance").assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_current_stage").assertTextContains("현재 스테이지 6")
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("20분")

        toggleInterval(checked = false)
        composeRule.onNodeWithTag("stage_selection_interval").assertIsOff()
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("이번 러닝: 스테이지 5")
        toggleInterval(checked = true)
        composeRule.onNodeWithTag("stage_selection_challenge").performScrollTo().performClick()
        composeRule.onNodeWithTag("stage_selection_interval").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("도전 대상: 스테이지 7")
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("24분")

        composeRule.runOnUiThread { navController.popBackStack() }
        // 돌아오면 출발을 누른 단계 시트가 그대로 열려 있다. 시트에서 이번 주 진행을 보고, 닫은 뒤 홈 섬 이름표에서 현재 단계를 본다.
        composeRule
            .onNodeWithTag("stage_weekly_progress")
            .assertTextContains("1번째", substring = true)
            .assertContentDescriptionContains("0회 완료, 목표 3회", substring = true)
        closeSheet()
        composeRule.onNodeWithTag("stage_current_stage").assertTextContains("현재 스테이지 6")
        openStageStart()
        composeRule.onNodeWithTag("stage_selection_interval").assertIsOff()
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("이번 러닝: 스테이지 6")
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("22분")
        toggleInterval(checked = true)
        selectStage(5)
        composeRule.runOnUiThread { navController.popBackStack() }
        openStageStart()
        composeRule.onNodeWithTag("stage_selection_interval").assertIsOff()
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("이번 러닝: 스테이지 6")
    }

    @Test
    fun `기본 도전 회차도 유지를 선택하면 인터벌을 고를 수 있다`() {
        show(FakeTodayRunPlanReader(readyStagePlan(completedRuns = 2, current = 6)))
        openStageStart()
        composeRule.onNodeWithTag("stage_selection_challenge").assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_interval").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_maintenance").performScrollTo().performClick()
        composeRule.onNodeWithTag("stage_selection_interval").assertIsOff()
        toggleInterval(checked = true)
        composeRule.onNodeWithTag("stage_selection_interval").assertIsOn()
        composeRule.onNodeWithTag("stage_selection_maintenance").assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("22분")
        composeRule.onNodeWithTag("stage_selection_challenge").performScrollTo().performClick()
        composeRule.onNodeWithTag("stage_selection_interval").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("24분")
    }

    private fun show(reader: FakeTodayRunPlanReader) {
        composeRule.setContent {
            navController = rememberNavController()
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(todayRunPlanReader = reader, navController = navController)
            }
        }
    }

    private fun openStageStart() {
        // 출발은 지금 단계 섬을 눌러 연 단계 시트 안에 있다. 출발 준비에서 돌아오면 시트가 이미 열려 있다.
        if (composeRule.onAllNodesWithTag("stage_start_run").fetchSemanticsNodes().isEmpty()) {
            composeRule.onNodeWithTag("stage_node_current").performClick()
        }
        composeRule.onNodeWithTag("stage_start_run").performScrollTo().performClick()
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.STAGE_RUN_START, navController.currentDestination?.route) }
    }

    private fun closeSheet() {
        composeRule.onNodeWithText("닫기").performScrollTo().performClick()
        composeRule.onNodeWithTag("stage_start_run").assertDoesNotExist()
    }

    private fun selectStage(number: Int) {
        composeRule.onNodeWithTag("stage_selection_picker").performScrollTo().performClick()
        composeRule.onNodeWithTag("stage_selection_option_$number").performScrollTo().performClick()
    }

    private fun toggleInterval(checked: Boolean) {
        composeRule.onNodeWithTag("stage_selection_interval").performScrollTo().performClick()
        // 005 ViewModel의 Flow가 선택을 반영한 뒤 다음 조작을 한다.
        val expected = if (checked) ToggleableState.On else ToggleableState.Off
        composeRule.waitUntil {
            val node = composeRule.onNodeWithTag("stage_selection_interval").fetchSemanticsNode()
            node.config[SemanticsProperties.ToggleableState] == expected
        }
    }
}
