package com.learnrun.app.navigation

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.navigation.compose.rememberNavController
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.stage.model.TodayRunPlan
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 작은 화면(360×640dp)에서도 아래 안내 카드가 지금 단계 노드를 덮지 않아 노드를 눌러 단계 시트를 열 수 있다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class, qualifiers = "w360dp-h640dp")
class StageHomeSmallScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun show(plan: TodayRunPlan) {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(
                    hasValidMeasurement = false,
                    todayRunPlanReader = FakeTodayRunPlanReader(plan),
                    navController = rememberNavController(),
                )
            }
        }
        composeRule.waitForIdle()
    }

    private fun assertNodeOpensSheet() {
        composeRule.onNodeWithTag("stage_node_current").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("stage_start_run").assertExists()
    }

    @Test
    fun `가입 직후 첫 안내 카드가 있어도 지금 단계 노드를 눌러 시트를 연다`() {
        show(readyStagePlan(completedRuns = 0, current = 1))
        assertNodeOpensSheet()
    }

    @Test
    fun `이번 주 회차 중에도 지금 단계 노드를 눌러 시트를 연다`() {
        show(readyStagePlan(completedRuns = 2, current = 5))
        assertNodeOpensSheet()
    }

    @Test
    fun `재선택 안내와 낮은 단계 제안이 함께 떠도 지금 단계 노드를 눌러 시트를 연다`() {
        show(readyStagePlan(completedRuns = 0, current = 1).copy(reselectionRequired = true, lowerStageSuggestion = true))
        assertNodeOpensSheet()
    }
}
