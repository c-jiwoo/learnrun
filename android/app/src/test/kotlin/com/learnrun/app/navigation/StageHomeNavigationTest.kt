package com.learnrun.app.navigation

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.feature.assessment.locked.StageLockedTestTags
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class StageHomeNavigationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var navController: NavHostController

    private fun show(reader: FakeTodayRunPlanReader) {
        composeRule.setContent {
            navController = rememberNavController()
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(
                    hasValidMeasurement = false,
                    todayRunPlanReader = reader,
                    navController = navController,
                )
            }
        }
    }

    @Test
    fun `첫 plan 방출 전에는 잠금이나 출발 버튼 대신 로딩을 표시한다`() {
        val reader = FakeTodayRunPlanReader()
        show(reader)
        composeRule.onNodeWithTag("stage_loading").assertIsDisplayed()
        composeRule.onNodeWithTag(StageLockedTestTags.START).assertDoesNotExist()
        composeRule.onNodeWithTag("stage_start_run").assertDoesNotExist()

        composeRule.runOnIdle { reader.publish(readyStagePlan()) }
        composeRule.onNodeWithTag("stage_current_stage").assertTextContains("5", substring = true)
        openSheet("stage_node_current")
        composeRule.onNodeWithTag("stage_weekly_progress").assertTextContains("1번째", substring = true)
        composeRule.onNodeWithTag("stage_next_goal").assertTextContains("20", substring = true)
    }

    @Test
    fun `홈은 reader의 최신 주간 안내와 목표를 표시한다`() {
        val reader = FakeTodayRunPlanReader(readyStagePlan())
        show(reader)
        composeRule.runOnIdle { reader.publish(readyStagePlan(completedRuns = 2, current = 6)) }

        composeRule.onNodeWithTag("stage_current_stage").assertTextContains("6", substring = true)
        // 오늘 추천 회차(기록 도전) 섬을 눌러 단계 시트를 연다.
        openSheet("stage_node_next")
        composeRule.onNodeWithTag("stage_weekly_progress").assertTextContains("3번째", substring = true)
        composeRule.onNodeWithTag("stage_next_kind").assertTextContains("기록 도전", substring = true)
        composeRule.onNodeWithTag("stage_next_goal").assertTextContains("24", substring = true)
    }

    @Test
    fun `홈 출발은 스테이지 준비로 가고 선택은 최신 plan으로 해석한다`() {
        val reader = FakeTodayRunPlanReader(readyStagePlan())
        show(reader)
        openStageStart()
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.STAGE_RUN_START, navController.currentDestination?.route) }
        composeRule.onNodeWithTag("stage_selection_maintenance").assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_challenge").performClick().assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("22", substring = true)

        composeRule.runOnIdle { reader.publish(readyStagePlan(current = 6)) }
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("7", substring = true)
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("24", substring = true)
    }

    @Test
    fun `새 출발 준비 진입은 이전 선택을 이어 쓰지 않는다`() {
        show(FakeTodayRunPlanReader(readyStagePlan()))
        openStageStart()
        composeRule.onNodeWithTag("stage_selection_challenge").performClick()
        composeRule.runOnUiThread { navController.popBackStack() }
        openStageStart()

        composeRule.onNodeWithTag("stage_selection_maintenance").assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("5", substring = true)
    }

    @Test
    fun `마지막 기본 도전 회차도 현재 단계 기록 유지로 바꿀 수 있다`() {
        show(FakeTodayRunPlanReader(readyStagePlan(completedRuns = 2)))
        openStageStart()
        composeRule.onNodeWithTag("stage_selection_challenge").assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("6", substring = true)

        composeRule.onNodeWithTag("stage_selection_maintenance").performClick().assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("5", substring = true)
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("20", substring = true)
    }

    @Test
    fun `선택한 도전이 더 이상 유효하지 않으면 현재 단계 유지로 돌아간다`() {
        val reader = FakeTodayRunPlanReader(maximumStagePlan(atMaximum = false))
        show(reader)
        openStageStart()
        composeRule.onNodeWithTag("stage_selection_challenge").assertIsSelected()
        composeRule.runOnIdle {
            reader.publish(maximumStagePlan())
        }

        composeRule.onNodeWithTag("stage_selection_maintenance").assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("60", substring = true)
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("70", substring = true)
        composeRule.onNodeWithTag("stage_selection_challenge").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_invalid").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_locked").assertDoesNotExist()
    }

    @Test
    fun `첫 측정 잠금 버튼은 FIRST 측정 준비로 간다`() {
        show(FakeTodayRunPlanReader(TodayRunPlan(1L, StageReadiness.NEEDS_FIRST_ASSESSMENT)))
        composeRule.onNodeWithTag(StageLockedTestTags.START).performClick()

        composeRule.onNodeWithTag("run_start_assessment_first").assertIsDisplayed()
        composeRule.onNodeWithTag("stage_selection_maintenance").assertDoesNotExist()
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.FIRST_ASSESSMENT_START, navController.currentDestination?.route) }
    }

    @Test
    fun `최고 단계 실력 재기는 기존 재측정 진입을 거쳐 재측정 준비로 간다`() {
        show(FakeTodayRunPlanReader(maximumStagePlan()))
        composeRule.onNodeWithTag("stage_current_stage").assertTextContains("60", substring = true)
        openSheet("stage_node_current")
        composeRule.onNodeWithTag("stage_start_run").assertIsEnabled()
        openStageStart()
        composeRule.onNodeWithTag("stage_selection_maintenance").assertIsEnabled().assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("70", substring = true)
        composeRule.onNodeWithTag("stage_selection_challenge").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_reassess").performScrollTo().performClick()

        composeRule.onNodeWithTag("run_start_assessment_reassessment").assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.REASSESSMENT_START, navController.currentDestination?.route) }
        composeRule.runOnUiThread { navController.popBackStack() }
        composeRule.onNodeWithTag("stage_selection_reassess").assertIsDisplayed()
    }

    @Test
    fun `120분 상한에서도 홈과 현재 단계 유지 선택이 열려 있다`() {
        show(FakeTodayRunPlanReader(maximumStagePlan(firstStage = 1, firstDurationMs = 7_140_000)))
        composeRule.onNodeWithTag("stage_current_stage").assertTextContains("2", substring = true)
        openSheet("stage_node_current")
        composeRule.onNodeWithTag("stage_start_run").assertIsEnabled()
        openStageStart()
        composeRule.onNodeWithTag("stage_selection_maintenance").assertIsEnabled().assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("120", substring = true)
        composeRule.onNodeWithTag("stage_selection_challenge").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_reassess").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("stage_selection_locked").assertDoesNotExist()
    }

    @Test
    fun `준비 중 plan이 잠기면 종류 선택 대신 측정 잠금을 표시한다`() {
        val reader = FakeTodayRunPlanReader(readyStagePlan())
        show(reader)
        openStageStart()
        composeRule.runOnIdle { reader.publish(TodayRunPlan(9L, StageReadiness.NEEDS_FIRST_ASSESSMENT)) }

        composeRule.onNodeWithTag(StageLockedTestTags.LOCKED).assertIsDisplayed()
        composeRule.onNodeWithTag("stage_selection_challenge").assertDoesNotExist()
    }

    // 홈 출발은 섬 노드를 눌러 연 단계 시트 안에 있다.
    private fun openSheet(nodeTag: String) {
        composeRule.onNodeWithTag(nodeTag).performClick()
        composeRule.waitForIdle()
    }

    private fun openStageStart() {
        if (composeRule.onAllNodesWithTag("stage_start_run").fetchSemanticsNodes().isEmpty()) openSheet("stage_node_current")
        composeRule.onNodeWithTag("stage_start_run").performScrollTo().performClick()
    }
}
