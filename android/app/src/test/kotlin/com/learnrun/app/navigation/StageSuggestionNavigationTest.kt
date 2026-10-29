package com.learnrun.app.navigation

import androidx.activity.ComponentActivity
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.stage.LowerStageSuggestionMarker
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.feature.stage.usecase.MarkLowerStageSuggested
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
// 기본 Robolectric 화면(320×470dp)은 실제 폰보다 작아 홈 아래 안내 카드가 섬 노드를 덮는다. 섬을 눌러 단계 시트를 열 수 있게 폰 크기로 띄운다.
@Config(sdk = [36], application = android.app.Application::class, qualifiers = "w411dp-h891dp")
class StageSuggestionNavigationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var navController: NavHostController

    @Test
    fun `실제 홈 콜백이 표시 이력을 한 번 저장하고 안내와 4회 완료를 유지한다`() {
        val marker = SuggestionMarker(readyStagePlan(completedRuns = 4).copy(lowerStageSuggestion = true))
        show(marker)
        assertSuggestion()
        composeRule.runOnIdle {
            assertEquals(listOf(marker.identity()), marker.calls)
            assertEquals(false, marker.plan.lowerStageSuggestion)
            marker.publish(marker.plan.copy(version = 100, reselectionRequired = true))
        }
        assertSuggestion()
        composeRule.onNodeWithTag("stage_current_stage").assertTextContains("5", substring = true)
        composeRule.runOnIdle { assertEquals(1, marker.calls.size) }

        // 출발은 지금 단계 섬을 눌러 연 단계 시트 안에 있다. 시트에서 이번 주 5번째 회차임을 함께 본다.
        composeRule.onNodeWithTag("stage_node_current").performClick()
        composeRule.onNodeWithTag("stage_weekly_progress").assertTextContains("5번째", substring = true)
        composeRule.onNodeWithTag("stage_start_run").performScrollTo().performClick()
        composeRule.onNodeWithTag("stage_selection_maintenance").assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("5", substring = true)
        composeRule.onNodeWithTag("stage_lower_suggestion").assertDoesNotExist()
    }

    @Test
    fun `다른 탭과 출발 준비는 표시 이력을 쓰지 않고 같은 주 홈 재진입은 재노출하지 않는다`() {
        val marker = SuggestionMarker(readyStagePlan())
        show(marker)
        tab(TopLevelDestination.RECORDS)
        composeRule.runOnIdle { marker.publish(marker.plan.copy(lowerStageSuggestion = true)) }
        composeRule.waitForIdle()
        composeRule.runOnIdle { assertEquals(0, marker.calls.size) }
        tab(TopLevelDestination.SETTINGS)
        composeRule.runOnUiThread { navController.navigate(LearnRunRoutes.STAGE_RUN_START) }
        composeRule.onNodeWithTag("stage_selection_maintenance").assertIsSelected()
        composeRule.runOnIdle { assertEquals(0, marker.calls.size) }

        // 출발 준비 화면에는 하단 탭이 없어 뒤로 가서 홈 탭을 누른다.
        composeRule.runOnUiThread { navController.popBackStack() }
        tab(TopLevelDestination.STAGE)
        assertSuggestion()
        composeRule.runOnIdle { assertEquals(1, marker.calls.size) }
        tab(TopLevelDestination.RECORDS)
        tab(TopLevelDestination.STAGE)
        composeRule.onNodeWithTag("stage_current_stage").assertIsDisplayed()
        composeRule.onNodeWithTag("stage_lower_suggestion").assertDoesNotExist()
        composeRule.runOnIdle { assertEquals(1, marker.calls.size) }
    }

    @Test
    fun `주와 단계가 바뀌면 이전 안내를 비우고 새 적격 계획의 식별자로 기록한다`() {
        val marker = SuggestionMarker(readyStagePlan().copy(lowerStageSuggestion = true))
        show(marker)
        assertSuggestion()
        val nextWeek = requireNotNull(marker.plan.weekStart).plusWeeks(1)
        composeRule.runOnIdle {
            marker.publish(readyStagePlan(current = 6))
        }
        composeRule.onNodeWithTag("stage_lower_suggestion").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_current_stage").assertTextContains("6", substring = true)
        composeRule.runOnIdle {
            marker.publish(marker.plan.copy(weekStart = nextWeek, lowerStageSuggestion = true))
        }
        assertSuggestion()
        composeRule.runOnIdle {
            assertEquals(2, marker.calls.size)
            assertEquals(Triple(marker.plan.ladderId!!, 6, nextWeek), marker.calls.last())
        }
        composeRule.runOnIdle { marker.publish(marker.plan.copy(weekStart = nextWeek.plusWeeks(1))) }
        composeRule.onNodeWithTag("stage_lower_suggestion").assertDoesNotExist()
        composeRule.runOnIdle { marker.publish(marker.plan.copy(lowerStageSuggestion = true)) }
        assertSuggestion()
        composeRule.runOnIdle {
            assertEquals(3, marker.calls.size)
            marker.publish(marker.plan.copy(ladderId = Id(UUID(0, 100))))
        }
        composeRule.onNodeWithTag("stage_lower_suggestion").assertDoesNotExist()
    }

    @Test
    fun `계정이 바뀌면 이전 홈 안내를 버리고 새 계정의 reader 값을 기다린다`() {
        val account = mutableStateOf<Id?>(Id(UUID(0, 1)))
        val marker = SuggestionMarker(readyStagePlan().copy(lowerStageSuggestion = true))
        show(marker, account)
        assertSuggestion()
        composeRule.runOnIdle {
            marker.publish(TodayRunPlan(2, StageReadiness.NEEDS_FIRST_ASSESSMENT))
            account.value = Id(UUID(0, 2))
        }
        composeRule.onNodeWithTag("stage_lower_suggestion").assertDoesNotExist()
        composeRule.runOnIdle { assertEquals(1, marker.calls.size) }
        composeRule.runOnIdle {
            marker.publish(readyStagePlan().copy(ladderId = Id(UUID(0, 200)), lowerStageSuggestion = true))
        }
        assertSuggestion()
        composeRule.runOnIdle {
            assertEquals(2, marker.calls.size)
            assertEquals(Id(UUID(0, 200)), marker.calls.last().first)
        }
    }

    @Test
    fun `잠금 상태에서는 제안 플래그가 있어도 안내하거나 저장하지 않는다`() {
        val marker = SuggestionMarker(TodayRunPlan(1, StageReadiness.NEEDS_FIRST_ASSESSMENT, lowerStageSuggestion = true))
        show(marker)
        composeRule.onNodeWithTag("stage_lower_suggestion").assertDoesNotExist()
        composeRule.runOnIdle { assertEquals(0, marker.calls.size) }
    }

    @Test
    fun `저장 실패는 홈을 닫지 않고 다음 방문에서만 다시 시도한다`() {
        val marker = SuggestionMarker(readyStagePlan().copy(lowerStageSuggestion = true)).apply { fail = true }
        show(marker)
        assertSuggestion()
        composeRule.runOnIdle {
            assertEquals(1, marker.calls.size)
            assertEquals(true, marker.plan.lowerStageSuggestion)
            marker.publish(marker.plan.copy(version = 100))
        }
        assertSuggestion()
        composeRule.runOnIdle { assertEquals(1, marker.calls.size) }
        tab(TopLevelDestination.RECORDS)
        composeRule.runOnIdle { marker.fail = false }
        tab(TopLevelDestination.STAGE)
        assertSuggestion()
        composeRule.runOnIdle {
            assertEquals(2, marker.calls.size)
            assertEquals(false, marker.plan.lowerStageSuggestion)
        }
    }

    private fun show(
        marker: SuggestionMarker,
        account: MutableState<Id?> = mutableStateOf(null),
    ) {
        composeRule.setContent {
            navController = rememberNavController()
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(
                    todayRunPlanReader = marker.reader,
                    markLowerStageSuggested = MarkLowerStageSuggested(marker),
                    stageAccountId = account.value,
                    navController = navController,
                )
            }
        }
    }

    private fun assertSuggestion() {
        composeRule.onNodeWithTag("stage_lower_suggestion").performScrollTo().assertIsDisplayed()
        composeRule.waitForIdle()
    }

    private fun tab(destination: TopLevelDestination) {
        composeRule.onNodeWithTag(NavigationTestTags.tab(destination)).performClick()
        composeRule.waitForIdle()
    }

    private class SuggestionMarker(
        initial: TodayRunPlan,
    ) : LowerStageSuggestionMarker {
        val reader = FakeTodayRunPlanReader(initial)
        var plan = initial
            private set
        val calls = mutableListOf<Triple<Id, Int, LocalDate>>()
        var fail = false

        fun publish(next: TodayRunPlan) {
            plan = next
            reader.publish(next)
        }

        fun identity() = Triple(requireNotNull(plan.ladderId), requireNotNull(plan.currentStageNumber), requireNotNull(plan.weekStart))

        override suspend fun markShown(
            ladderId: Id,
            currentStageNumber: Int,
            weekStart: LocalDate,
        ): DomainResult<Unit> {
            calls += Triple(ladderId, currentStageNumber, weekStart)
            if (fail) return DomainResult.Failure(DomainError.Unavailable())
            if (calls.last() == identity()) publish(plan.copy(lowerStageSuggestion = false))
            return DomainResult.Success(Unit)
        }
    }
}
