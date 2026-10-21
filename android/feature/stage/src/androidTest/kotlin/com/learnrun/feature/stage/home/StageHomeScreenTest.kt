package com.learnrun.feature.stage.home

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.stage.model.ChallengeAvailability
import com.learnrun.core.domain.stage.model.IntervalStyle
import com.learnrun.core.domain.stage.model.ResolvedRunTarget
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.TodayRunPlan
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Duration
import java.time.LocalDate
import java.util.UUID

// T026: SC-001, US1-4·6. 스크롤 없이 핵심 안내를 보고 잠금 내용은 주입한 slot만 쓴다.
@RunWith(AndroidJUnit4::class)
class StageHomeScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val ladderId = Id(UUID.fromString("00400000-0000-4000-8000-000000000001"))
    private val paceRange = PaceRange(fastSecPerKm = 345.0, slowSecPerKm = 375.0)
    private val maintenanceGoal = Goal(axis = Axis.DURATION, durationMs = Duration.ofMinutes(20).toMillis())
    private val challengeGoal = Goal(axis = Axis.DURATION, durationMs = Duration.ofMinutes(22).toMillis())

    @Test
    fun readyShowsCurrentStageAxisProgressAndNextMaintenanceGoalOnOneScreen() {
        show(readyPlan())

        composeRule.onNodeWithTag("stage_current_stage").assertIsDisplayed().assertTextContains("5", substring = true)
        composeRule.onNodeWithTag("stage_axis").assertIsDisplayed().assertTextContains("이어 달리는 시간", substring = true)
        composeRule.onNodeWithTag("stage_weekly_progress").assertIsDisplayed().assertTextContains("0/3", substring = true)
        composeRule.onNodeWithTag("stage_next_kind").assertIsDisplayed().assertTextContains("기록 유지", substring = true)
        composeRule
            .onNodeWithTag("stage_next_goal")
            .assertIsDisplayed()
            .assertTextContains("20", substring = true)
            .assertTextContains("분", substring = true)
        composeRule.onNodeWithTag("stage_start_run").assertIsDisplayed()
        composeRule.onNodeWithText("테스트 잠금 내용").assertDoesNotExist()
        assertNoUnitText()
    }

    @Test
    fun twoCompletionsUpdateNextRunToChallengeAndItsGoal() {
        val plan = mutableStateOf(readyPlan())
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                StageHomeScreen(
                    plan = plan.value,
                    lockedContent = { Text("테스트 잠금 내용") },
                    onStartRun = {},
                )
            }
        }
        composeRule.onNodeWithTag("stage_weekly_progress").assertTextContains("0/3", substring = true)
        composeRule.onNodeWithTag("stage_next_kind").assertTextContains("기록 유지", substring = true)
        composeRule.onNodeWithTag("stage_next_goal").assertTextContains("20", substring = true)

        composeRule.runOnIdle { plan.value = readyPlan(completedRuns = 2).copy(version = 2L) }

        composeRule.onNodeWithTag("stage_current_stage").assertIsDisplayed().assertTextContains("5", substring = true)
        composeRule.onNodeWithTag("stage_axis").assertIsDisplayed().assertTextContains("이어 달리는 시간", substring = true)
        composeRule.onNodeWithTag("stage_weekly_progress").assertIsDisplayed().assertTextContains("2/3", substring = true)
        composeRule.onNodeWithTag("stage_next_kind").assertIsDisplayed().assertTextContains("기록 도전", substring = true)
        composeRule
            .onNodeWithTag("stage_next_goal")
            .assertIsDisplayed()
            .assertTextContains("22", substring = true)
            .assertTextContains("분", substring = true)
        composeRule.onNodeWithText("테스트 잠금 내용").assertDoesNotExist()
        assertNoUnitText()
    }

    @Test
    fun readyStartInvokesSuppliedCallbackOnce() {
        var starts = 0
        show(readyPlan(), onStartRun = { starts++ })
        composeRule.runOnIdle { assertEquals(0, starts) }

        composeRule.onNodeWithTag("stage_start_run").assertIsDisplayed().performClick()

        composeRule.runOnIdle { assertEquals(1, starts) }
    }

    @Test
    fun needsOnboardingShowsOnlySuppliedLockedContent() {
        assertLocked(StageReadiness.NEEDS_ONBOARDING)
    }

    @Test
    fun needsFirstAssessmentShowsOnlySuppliedLockedContent() {
        assertLocked(StageReadiness.NEEDS_FIRST_ASSESSMENT)
    }

    @Test
    fun needsLadderSelectionShowsOnlySuppliedLockedContent() {
        assertLocked(StageReadiness.NEEDS_LADDER_SELECTION)
    }

    private fun assertLocked(readiness: StageReadiness) {
        var starts = 0
        val lockedText = "주입한 잠금 내용: ${readiness.name}"
        show(
            plan = TodayRunPlan(version = 1L, readiness = readiness),
            lockedContent = { Text(lockedText) },
            onStartRun = { starts++ },
        )

        composeRule.onNodeWithText(lockedText).assertIsDisplayed()
        composeRule.onAllNodesWithText(lockedText, useUnmergedTree = true).assertCountEquals(1)
        composeRule.onAllNodes(hasText("", substring = true), useUnmergedTree = true).assertCountEquals(1)
        listOf(
            "stage_current_stage",
            "stage_axis",
            "stage_weekly_progress",
            "stage_next_kind",
            "stage_next_goal",
            "stage_start_run",
        ).forEach { composeRule.onNodeWithTag(it, useUnmergedTree = true).assertDoesNotExist() }
        listOf("이어 달리는 시간", "기록 유지", "기록 도전", "달리기 시작", "측정 시작", "0/3").forEach {
            composeRule.onAllNodesWithText(it, substring = true, useUnmergedTree = true).assertCountEquals(0)
        }
        composeRule.onAllNodes(hasClickAction(), useUnmergedTree = true).assertCountEquals(0)
        composeRule.runOnIdle { assertEquals(0, starts) }
        assertNoUnitText()
    }

    private fun assertNoUnitText() {
        listOf("유닛", "unit").forEach {
            composeRule.onAllNodesWithText(it, substring = true, ignoreCase = true, useUnmergedTree = true).assertCountEquals(0)
        }
    }

    private fun show(
        plan: TodayRunPlan,
        lockedContent: @Composable () -> Unit = { Text("테스트 잠금 내용") },
        onStartRun: () -> Unit = {},
    ) {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                StageHomeScreen(plan = plan, lockedContent = lockedContent, onStartRun = onStartRun)
            }
        }
    }

    private fun readyPlan(completedRuns: Int = 0): TodayRunPlan {
        val kind = if (completedRuns == 2) RunSlotKind.CHALLENGE else RunSlotKind.MAINTENANCE
        return TodayRunPlan(
            version = 1L,
            readiness = StageReadiness.READY,
            axis = Axis.DURATION,
            currentStageNumber = 5,
            ladderId = ladderId,
            weekStart = LocalDate.of(2026, 10, 19),
            weeklyFrequency = 3,
            completedRuns = completedRuns,
            nextSlotIndex = completedRuns + 1,
            defaultKind = kind,
            defaultSelection = RunSelection(kind = kind),
            selectableStages = 1..5,
            maintenance =
                ResolvedRunTarget(
                    kind = RunSlotKind.MAINTENANCE,
                    axis = Axis.DURATION,
                    targetDistanceMeters = null,
                    ladderId = ladderId,
                    currentStageNumber = 5,
                    selectedStageNumber = 5,
                    challengeStageNumber = null,
                    challengeGoal = null,
                    goal = maintenanceGoal,
                    paceRange = paceRange,
                    intervalStyle = null,
                ),
            challenge = ChallengeAvailability.Available(targetStage = 6, goal = challengeGoal, paceRange = paceRange),
            intervalStyle = IntervalStyle.STANDARD,
        )
    }
}
