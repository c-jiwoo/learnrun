package com.learnrun.app.navigation

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.compose.rememberNavController
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 첫 여정 안내는 제거됐지만 주간 목표 등 다른 카드의 접기·복원과 전환 애니메이션은 유지한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class StageHomeCardToggleTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `주간 목표 카드를 접으면 토글 버튼이 남고 버튼을 누르면 다시 펼친다`() {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(
                    hasValidMeasurement = false,
                    todayRunPlanReader = FakeTodayRunPlanReader(readyStagePlan(completedRuns = 3, current = 5)),
                    navController = rememberNavController(),
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("이번 주 목표를 채웠어요").assertExists()
        composeRule.onNodeWithTag("stage_home_card").assertExists()
        composeRule.onNodeWithTag("stage_home_card_toggle").assertDoesNotExist()

        composeRule.onNodeWithContentDescription("안내 접기").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("stage_home_card").assertDoesNotExist()

        composeRule.onNodeWithTag("stage_home_card_toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("stage_home_card").assertExists()
        composeRule.onNodeWithTag("stage_home_card_toggle").assertDoesNotExist()
    }

    // S15P31E104-663: 접기·펴기는 한 번에 바뀌지 않고 애니메이션으로 이어진다. 다 바뀐 뒤에는 섬 노드를 그대로 누를 수 있다.
    @Test
    fun `안내를 접는 동안 카드가 바로 사라지지 않고 다 접힌 뒤 섬을 누를 수 있다`() {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(
                    hasValidMeasurement = false,
                    todayRunPlanReader = FakeTodayRunPlanReader(readyStagePlan(completedRuns = 3, current = 5)),
                    navController = rememberNavController(),
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithContentDescription("안내 접기").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithTag("stage_home_card").assertExists()

        composeRule.mainClock.advanceTimeBy(FOLD_SETTLE_MILLIS)
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("stage_home_card").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_node_current").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("stage_start_run").assertExists()
    }

    private companion object {
        // 카드 접기(exit)와 섬 옮기기(enter)가 다 끝나고 이름표가 다시 떠오를 만큼
        const val FOLD_SETTLE_MILLIS = 2_000L
    }
}
