package com.learnrun.feature.stage.selection

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.model.ChallengeAvailability
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.ResolvedRunTarget
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.StageSelection
import com.learnrun.core.domain.stage.model.TodayRunPlan
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class RunSelectionPanelTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun callbackDoesNotChangeSelectionUntilParentSuppliesIt() {
        val selection = mutableStateOf(RunSelection(RunSlotKind.MAINTENANCE))
        val changes = mutableListOf<RunSelection>()
        composeRule.setContent {
            LearnRunTheme {
                RunSelectionPanel(readyPlan(), selection.value, changes::add, onReassess = {})
            }
        }

        composeRule.onNodeWithTag("stage_selection_maintenance").assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("20분")
        composeRule.onNodeWithTag("stage_selection_challenge").performClick()
        composeRule.runOnIdle { assertEquals(listOf(RunSelection(RunSlotKind.CHALLENGE)), changes) }
        composeRule.onNodeWithTag("stage_selection_maintenance").assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_challenge").assertIsNotSelected()
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("20분")

        composeRule.runOnIdle { selection.value = changes.single() }
        composeRule.onNodeWithTag("stage_selection_challenge").assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("도전 대상: 6단계")
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("22분")
        composeRule.onNodeWithTag("stage_selection_maintenance").performClick()
        composeRule.runOnIdle { assertEquals(RunSelection(RunSlotKind.MAINTENANCE), changes.last()) }
    }

    @Test
    fun firstMiddleLastAndExtraSlotsAllowChallengeEvenWhileJudgementIsPending() {
        val plan = mutableStateOf(readyPlan())
        val changes = mutableListOf<RunSelection>()
        composeRule.setContent {
            RunSelectionPanel(plan.value, RunSelection(RunSlotKind.CHALLENGE), changes::add, onReassess = {})
        }
        for (completed in listOf(0, 1, 2, 3, 6)) {
            composeRule.runOnIdle {
                val kind = if (completed == 2) RunSlotKind.CHALLENGE else RunSlotKind.MAINTENANCE
                plan.value =
                    readyPlan().copy(
                        completedRuns = completed,
                        nextSlotIndex = completed + 1,
                        defaultKind = kind,
                        defaultSelection = RunSelection(kind),
                        judgementPendingRunIds = listOf(Id(UUID(0, 2))),
                    )
            }
            composeRule
                .onNodeWithTag("stage_selection_challenge")
                .assertIsEnabled()
                .assertIsSelected()
                .performClick()
            composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("22분")
        }
        composeRule.runOnIdle {
            assertEquals(List(5) { RunSelection(RunSlotKind.CHALLENGE) }, changes)
        }
    }

    @Test
    fun pendingJudgementAllowsSwitchingBetweenMaintenanceAndChallenge() {
        val plan = readyPlan(Axis.RECORD).copy(judgementPendingRunIds = listOf(Id(UUID(0, 2))))
        val selection = mutableStateOf(RunSelection(RunSlotKind.MAINTENANCE))
        val changes = mutableListOf<RunSelection>()
        composeRule.setContent {
            LearnRunTheme {
                RunSelectionPanel(
                    plan,
                    selection.value,
                    onSelectionChange = {
                        changes.add(it)
                        selection.value = it
                    },
                    onReassess = {},
                )
            }
        }
        composeRule.onNodeWithTag("stage_selection_maintenance").assertIsEnabled().assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("5km · 32분")

        composeRule.onNodeWithTag("stage_selection_challenge").assertIsEnabled().performClick()

        composeRule.onNodeWithTag("stage_selection_challenge").assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("도전 대상: 6단계")
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("5km · 31분 20초")

        composeRule.onNodeWithTag("stage_selection_maintenance").assertIsEnabled().performClick()

        composeRule.onNodeWithTag("stage_selection_maintenance").assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("5km · 32분")
        composeRule.runOnIdle {
            assertEquals(listOf(RunSelection(RunSlotKind.CHALLENGE), RunSelection(RunSlotKind.MAINTENANCE)), changes)
            assertEquals(listOf(Id(UUID(0, 2))), plan.judgementPendingRunIds)
        }
    }

    @Test
    fun unsupportedLowerSelectionHasNoGoalAndChallengeCallbackNormalizesToCurrent() {
        val changes = mutableListOf<RunSelection>()
        show(RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(4)), onSelectionChange = changes::add)

        composeRule.onNodeWithTag("stage_selection_goal").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_invalid").assertIsDisplayed()
        composeRule.onNodeWithTag("stage_selection_maintenance").assertIsNotSelected().assertIsEnabled()
        composeRule.onNodeWithTag("stage_selection_challenge").assertIsNotSelected().performClick()
        composeRule.runOnIdle { assertEquals(listOf(RunSelection(RunSlotKind.CHALLENGE, StageSelection.Current)), changes) }
    }

    @Test
    fun unsupportedIntervalCanBeCorrectedToCurrentMaintenance() {
        val changes = mutableListOf<RunSelection>()
        show(RunSelection(RunSlotKind.INTERVAL), onSelectionChange = changes::add)

        composeRule.onNodeWithTag("stage_selection_goal").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_maintenance").assertIsNotSelected().performClick()
        composeRule.runOnIdle { assertEquals(listOf(RunSelection(RunSlotKind.MAINTENANCE)), changes) }
    }

    @Test
    fun challengeIncomingLowerIntentDisplaysResolvedNextStage() {
        show(RunSelection(RunSlotKind.CHALLENGE, StageSelection.Lower(4)))

        composeRule.onNodeWithTag("stage_selection_challenge").assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("6단계", substring = true)
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("22분")
    }

    @Test
    fun replacementPlanUpdatesTargetWithoutKeepingAnOldGoal() {
        val plan = mutableStateOf(readyPlan())
        composeRule.setContent {
            RunSelectionPanel(plan.value, RunSelection(RunSlotKind.CHALLENGE), {}, onReassess = {})
        }
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("22분")
        composeRule.runOnIdle {
            plan.value = readyPlan(Axis.RECORD)
        }
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("5km · 31분 20초")
    }

    @Test
    fun distanceChallengeUsesSuppliedGoalIncludingFractionalKilometers() {
        show(RunSelection(RunSlotKind.CHALLENGE), readyPlan(Axis.DISTANCE))

        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("3.3km")
    }

    @Test
    fun maximumStageReplacesChallengeWithReassessmentAndKeepsMaintenance() {
        var reassessments = 0
        val changes = mutableListOf<RunSelection>()
        show(
            RunSelection(RunSlotKind.CHALLENGE),
            maximumPlan(),
            changes::add,
            onReassess = { reassessments++ },
        )

        composeRule.onNodeWithText("최고 단계에 도달했어요").assertIsDisplayed()
        composeRule.onNodeWithTag("stage_selection_challenge").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_goal").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_reassess").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("stage_selection_maintenance").assertIsEnabled().performClick()
        composeRule.runOnIdle {
            assertEquals(1, reassessments)
            assertEquals(listOf(RunSelection(RunSlotKind.MAINTENANCE)), changes)
        }
    }

    @Test
    fun maximumStageStillDisplaysSelectedMaintenanceGoal() {
        show(RunSelection(RunSlotKind.MAINTENANCE), maximumPlan(firstStage = 1, firstDurationMs = 7_140_000))

        composeRule.onNodeWithTag("stage_selection_maintenance").assertIsEnabled().assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("2단계", substring = true)
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("120분")
        composeRule.onNodeWithTag("stage_selection_challenge").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_locked").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_reassess").assertIsDisplayed()
    }

    @Test
    fun thirtiethStepOfContinuationLadderKeepsItsActualNumberAndMaintenanceGoal() {
        show(RunSelection(RunSlotKind.MAINTENANCE), maximumPlan())

        composeRule.onNodeWithTag("stage_selection_maintenance").assertIsEnabled().assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("60단계", substring = true)
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("70분")
        composeRule.onNodeWithTag("stage_selection_challenge").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_invalid").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_locked").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_reassess").assertIsDisplayed()
    }

    @Test
    fun stalePlanDoesNotInventTargetOrAllowInvalidChoices() {
        val plan = readyPlan()
        show(RunSelection(RunSlotKind.CHALLENGE), plan.copy(maintenance = null))

        composeRule.onNodeWithTag("stage_selection_goal").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_invalid").assertIsDisplayed()
        composeRule.onNodeWithTag("stage_selection_maintenance").assertIsNotEnabled()
        composeRule.onNodeWithTag("stage_selection_challenge").assertIsNotEnabled()
    }

    @Test
    fun everyNonReadyStateLocksSelectionEvenIfOldTargetsRemain() {
        val plan = mutableStateOf(readyPlan().copy(readiness = StageReadiness.NEEDS_ONBOARDING))
        composeRule.setContent {
            RunSelectionPanel(plan.value, RunSelection(RunSlotKind.CHALLENGE), {}, onReassess = {})
        }
        for (readiness in StageReadiness.entries.filter { it != StageReadiness.READY }) {
            composeRule.runOnIdle { plan.value = readyPlan().copy(readiness = readiness) }
            composeRule.onNodeWithTag("stage_selection_locked").assertIsDisplayed()
            listOf("goal", "target_stage", "maintenance", "challenge", "reassess").forEach {
                composeRule.onNodeWithTag("stage_selection_$it").assertDoesNotExist()
            }
        }
    }

    private fun show(
        selection: RunSelection,
        plan: TodayRunPlan = readyPlan(),
        onSelectionChange: (RunSelection) -> Unit = {},
        onReassess: () -> Unit = {},
    ) {
        composeRule.setContent {
            LearnRunTheme {
                RunSelectionPanel(plan, selection, onSelectionChange, onReassess)
            }
        }
    }

    private fun maximumPlan(
        firstStage: Int = 31,
        firstDurationMs: Long = 720_000,
    ): TodayRunPlan {
        val calculator = LadderCalculator()
        val ladder =
            calculator.create(
                source = if (firstStage == 1) LadderSource.FIRST_ASSESSMENT else LadderSource.REASSESSMENT,
                axis = Axis.DURATION,
                targetDistanceMeters = null,
                firstGoal = Goal(Axis.DURATION, durationMs = firstDurationMs),
                firstPace = PaceRange(345.0, 375.0),
                firstStageNumber = firstStage,
                basis = LadderBasis(Id(UUID(0, 1)), ladderReservationId = Id(UUID(0, 2)), basisMeasurementId = Id(UUID(0, 3))),
                clock =
                    object : Clock {
                        override fun now(): Instant = Instant.parse("2026-10-19T00:00:00Z")

                        override fun zoneId(): ZoneId = ZoneId.of("Asia/Seoul")
                    },
            )
        val top = calculator.stepAt(ladder, ladder.maxStageNumber)!!
        val plan = readyPlan()
        return plan.copy(
            currentStageNumber = top.stageNumber,
            ladderId = ladder.id,
            selectableStages = firstStage..top.stageNumber,
            maintenance =
                plan.maintenance!!.copy(
                    ladderId = ladder.id,
                    currentStageNumber = top.stageNumber,
                    selectedStageNumber = top.stageNumber,
                    goal = top.maintenanceGoal,
                    paceRange = top.paceRange,
                ),
            challenge = ChallengeAvailability.MaxStageReached,
        )
    }

    private fun readyPlan(axis: Axis = Axis.DURATION): TodayRunPlan {
        val goal =
            when (axis) {
                Axis.DURATION -> Goal(axis = axis, durationMs = 1_200_000L)
                Axis.DISTANCE -> Goal(axis = axis, distanceMeters = 3_000.0)
                Axis.RECORD -> Goal(axis = axis, distanceMeters = 5_000.0, targetTimeMs = 1_920_000L)
                Axis.WEIGHT -> error("체중 목표는 스테이지 축이 아니다")
            }
        val challengeGoal =
            when (axis) {
                Axis.DURATION -> goal.copy(durationMs = 1_320_000L)
                Axis.DISTANCE -> goal.copy(distanceMeters = 3_300.0)
                Axis.RECORD -> goal.copy(targetTimeMs = 1_880_000L)
                Axis.WEIGHT -> error("체중 목표는 스테이지 축이 아니다")
            }
        val ladderId = Id(UUID(0, 1))
        val pace = PaceRange(fastSecPerKm = 345.0, slowSecPerKm = 375.0)
        return TodayRunPlan(
            version = 1L,
            readiness = StageReadiness.READY,
            axis = axis,
            currentStageNumber = 5,
            ladderId = ladderId,
            weekStart = LocalDate.of(2026, 10, 19),
            weeklyFrequency = 3,
            completedRuns = 0,
            nextSlotIndex = 1,
            defaultKind = RunSlotKind.MAINTENANCE,
            defaultSelection = RunSelection(RunSlotKind.MAINTENANCE),
            selectableStages = 1..5,
            maintenance =
                ResolvedRunTarget(
                    kind = RunSlotKind.MAINTENANCE,
                    axis = axis,
                    targetDistanceMeters = if (axis == Axis.RECORD) 5_000.0 else null,
                    ladderId = ladderId,
                    currentStageNumber = 5,
                    selectedStageNumber = 5,
                    challengeStageNumber = null,
                    challengeGoal = null,
                    goal = goal,
                    paceRange = pace,
                    intervalStyle = null,
                ),
            challenge = ChallengeAvailability.Available(6, challengeGoal, pace),
        )
    }
}
