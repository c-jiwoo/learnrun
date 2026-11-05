package com.learnrun.feature.stage.selection

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.model.ChallengeAvailability
import com.learnrun.core.domain.stage.model.IntervalStyle
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.ResolvedRunTarget
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.StageSelection
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.core.domain.stage.usecase.ResolveRunSelection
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
    fun intervalToggleIsOptInControlledAndCancelsWithoutLosingLowerStage() {
        val selection = mutableStateOf(RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(5)))
        val changes = mutableListOf<RunSelection>()
        composeRule.setContent { RunSelectionPanel(lowerPlan(), selection.value, changes::add, onReassess = {}) }

        composeRule
            .onNodeWithTag("stage_selection_interval")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .assertIsEnabled()
            .assertIsOff()
            .performClick()
        composeRule.runOnIdle {
            assertEquals(listOf(RunSelection(RunSlotKind.INTERVAL, StageSelection.Lower(5))), changes)
        }
        composeRule.onNodeWithTag("stage_selection_interval").assertIsOff()
        composeRule.runOnIdle { selection.value = changes.single() }
        composeRule.onNodeWithTag("stage_selection_interval").assertIsOn()
        composeRule.onNodeWithTag("stage_selection_maintenance").assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_challenge").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("20분")
        composeRule.onNodeWithTag("stage_selection_interval").performClick()
        composeRule.runOnIdle {
            assertEquals(RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(5)), changes.last())
            selection.value = changes.last()
        }
        composeRule.onNodeWithTag("stage_selection_interval").assertIsOff()
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("이번 러닝: 스테이지 5")
    }

    @Test
    fun intervalPickerKeepsKindAndLowerRecordPaceThenIncomingChallengeClearsInterval() {
        val plan = lowerPlan(axis = Axis.RECORD)
        val selection = mutableStateOf(RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(5)))
        composeRule.setContent { RunSelectionPanel(plan, selection.value, { selection.value = it }, onReassess = {}) }

        composeRule.onNodeWithTag("stage_selection_interval").performClick()
        composeRule.onNodeWithTag("stage_selection_picker").performClick()
        composeRule.onNodeWithTag("stage_selection_option_4").performScrollTo().performClick()
        composeRule.runOnIdle { assertEquals(RunSelection(RunSlotKind.INTERVAL, StageSelection.Lower(4)), selection.value) }
        composeRule.onNodeWithTag("stage_selection_interval").assertIsOn()
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("5km · 37분")
        composeRule.onNodeWithTag("stage_selection_pace").assertTextContains("7'09\" ~ 7'39\" /km", substring = true)

        // 기록 도전은 패널에서 고르지 않고 홈에서 넘겨받는다.
        composeRule.onNodeWithTag("stage_selection_challenge").assertDoesNotExist()
        composeRule.runOnIdle {
            selection.value = RunSelection.challenge()
            assertEquals(null, ResolveRunSelection()(plan, selection.value).getOrNull()!!.intervalStyle)
        }
        composeRule.onNodeWithTag("stage_selection_interval").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("도전 대상: 스테이지 7")
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("5km · 34분")
    }

    @Test
    fun defaultChallengeAllowsIntervalOnlyAfterSwitchingToMaintenance() {
        val plan = readyPlan().copy(defaultKind = RunSlotKind.CHALLENGE, defaultSelection = RunSelection(RunSlotKind.CHALLENGE))
        val selection = mutableStateOf(plan.defaultSelection!!)
        composeRule.setContent { RunSelectionPanel(plan, selection.value, { selection.value = it }, onReassess = {}) }

        composeRule.onNodeWithTag("stage_selection_interval").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_maintenance").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_challenge").assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_to_maintenance").performClick()
        composeRule
            .onNodeWithTag("stage_selection_interval")
            .assertIsEnabled()
            .assertIsOff()
            .performClick()
        composeRule.onNodeWithTag("stage_selection_interval").assertIsOn()
        composeRule.onNodeWithTag("stage_selection_maintenance").assertIsSelected()
        // 시작 화면에서는 기록 도전으로 되돌리지 못하고 홈에서 고르라는 안내만 남는다.
        composeRule.onNodeWithTag("stage_selection_challenge").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_to_maintenance").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_challenge_hint").assertTextContains("기록 도전은 홈에서 스테이지를 골라요")
    }

    @Test
    fun maximumStageIntervalShowsExperienceStyleAndKeepsMaintenanceGoal() {
        val plan = mutableStateOf(maximumPlan().copy(intervalStyle = IntervalStyle.WALK_RUN))
        val selection = mutableStateOf(RunSelection(RunSlotKind.MAINTENANCE))
        composeRule.setContent { RunSelectionPanel(plan.value, selection.value, { selection.value = it }, onReassess = {}) }

        composeRule
            .onNodeWithTag("stage_selection_interval")
            .assertTextContains("걷기·달리기 인터벌")
            .assertIsOff()
            .performClick()
        composeRule.onNodeWithTag("stage_selection_interval").assertIsOn()
        composeRule.onNodeWithTag("stage_selection_maintenance").assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("70분")
        composeRule.onNodeWithTag("stage_selection_challenge").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_reassess").assertIsDisplayed()
        composeRule.runOnIdle { plan.value = plan.value.copy(intervalStyle = IntervalStyle.STANDARD) }
        composeRule.onNodeWithTag("stage_selection_interval").assertTextContains("인터벌").assertIsOn()
        composeRule.onNodeWithText("걷기·달리기 인터벌").assertDoesNotExist()
    }

    @Test
    fun walkRunIntervalSelectionScreenshotState() {
        show(
            RunSelection(RunSlotKind.INTERVAL, StageSelection.Lower(5)),
            lowerPlan().copy(intervalStyle = IntervalStyle.WALK_RUN),
        )

        composeRule
            .onNodeWithTag("stage_selection_interval")
            .assertIsDisplayed()
            .assertIsOn()
            .assertTextContains("걷기·달리기 인터벌")
        composeRule.onNodeWithTag("stage_selection_maintenance").assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("이번 러닝: 스테이지 5")
        composeRule.onNodeWithTag("stage_selection_goal").assertIsDisplayed().assertTextContains("20분")
    }

    @Test
    fun lowerPickerIsControlledAndShowsCurrentStageSeparatelyFromSelectedGoal() {
        val selection = mutableStateOf(RunSelection(RunSlotKind.MAINTENANCE))
        val changes = mutableListOf<RunSelection>()
        val plan = lowerPlan()
        composeRule.setContent { RunSelectionPanel(plan, selection.value, changes::add, onReassess = {}) }

        composeRule.onNodeWithTag("stage_selection_picker").assertTextContains("스테이지 6", substring = true).performClick()
        composeRule.onNodeWithTag("stage_selection_option_5").performScrollTo().performClick()
        composeRule.runOnIdle {
            assertEquals(listOf(RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(5))), changes)
        }
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("스테이지 6", substring = true)
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("22분")

        composeRule.runOnIdle { selection.value = changes.single() }
        composeRule.onNodeWithTag("stage_selection_current_stage").assertTextContains("현재 스테이지 6")
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("이번 러닝: 스테이지 5")
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("20분")
        composeRule.onNodeWithTag("stage_selection_pace").assertTextContains("5'45\" ~ 6'15\" /km", substring = true)
        composeRule.onNodeWithTag("stage_selection_picker").performClick()
        composeRule.onNodeWithTag("stage_selection_option_5").performScrollTo().assertIsSelected()
        composeRule
            .onNodeWithTag("stage_selection_option_6")
            .performScrollTo()
            .assertIsNotSelected()
            .performClick()
        composeRule.runOnIdle { assertEquals(RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Current), changes.last()) }
    }

    @Test
    fun incomingCurrentPlusOneChallengeIsReadOnlyAndSwitchesBackToCurrentMaintenance() {
        val selection = mutableStateOf(RunSelection.challenge())
        composeRule.setContent { RunSelectionPanel(lowerPlan(), selection.value, { selection.value = it }, onReassess = {}) }

        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("도전 대상: 스테이지 7")
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("24분")
        composeRule.onNodeWithTag("stage_selection_picker").assertDoesNotExist()
        // 기록 도전에서는 인터벌 칸을 끌 수 없는 칸으로만 남긴다(누를 수 있는 스위치 없음).
        composeRule.onNodeWithTag("stage_selection_interval").assertDoesNotExist()
        composeRule.onNode(hasText("인터벌") and hasClickAction()).assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_challenge").performClick()
        composeRule.runOnIdle { assertEquals(RunSelection.challenge(), selection.value) }
        composeRule.onNodeWithTag("stage_selection_to_maintenance").performClick()
        composeRule.runOnIdle { assertEquals(RunSelection(RunSlotKind.MAINTENANCE), selection.value) }
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("스테이지 6", substring = true)
    }

    @Test
    fun recordLowerSelectionUsesItsOwnGoalAndPace() {
        show(RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(5)), lowerPlan(axis = Axis.RECORD))

        composeRule.onNodeWithTag("stage_selection_current_stage").assertTextContains("현재 스테이지 6")
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("5km · 36분")
        composeRule.onNodeWithTag("stage_selection_pace").assertTextContains("6'57\" ~ 7'27\" /km", substring = true)
    }

    @Test
    fun firstStageHasOnlyCurrentAndCannotOpenLowerPicker() {
        val plan = mutableStateOf(lowerPlan(current = 1))
        composeRule.setContent { RunSelectionPanel(plan.value, RunSelection(RunSlotKind.MAINTENANCE), {}, onReassess = {}) }

        composeRule.onNodeWithTag("stage_selection_picker").assertIsNotEnabled().assertTextContains("스테이지 1", substring = true)
        composeRule.onNodeWithTag("stage_selection_maintenance").assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_challenge").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_challenge_hint").assertIsDisplayed()
        composeRule.onNodeWithTag("stage_selection_option_0").assertDoesNotExist()

        composeRule.runOnIdle { plan.value = lowerPlan(current = 31, firstStage = 31) }
        composeRule.onNodeWithTag("stage_selection_picker").assertIsNotEnabled().assertTextContains("스테이지 31", substring = true)
        composeRule.onNodeWithTag("stage_selection_current_stage").assertTextContains("현재 스테이지 31")
        composeRule.onNodeWithTag("stage_selection_challenge_hint").assertIsDisplayed()
    }

    @Test
    fun numericMaximumKeepsLowerMaintenanceAvailable() {
        val selection = mutableStateOf(RunSelection(RunSlotKind.MAINTENANCE))
        val plan = lowerPlan(current = 2, firstDurationMs = 7_140_000L)
        composeRule.setContent { RunSelectionPanel(plan, selection.value, { selection.value = it }, onReassess = {}) }

        composeRule.onNodeWithTag("stage_selection_picker").performClick()
        composeRule.onNodeWithTag("stage_selection_option_1").performClick()
        composeRule.onNodeWithTag("stage_selection_current_stage").assertTextContains("현재 스테이지 2")
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("119분")
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("이번 러닝: 스테이지 1")
        composeRule.onNodeWithTag("stage_selection_challenge").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_reassess").assertIsDisplayed()
    }

    @Test
    fun continuationLadderPickerScrollsWithinItsThirtyStagesAndAllowsLowerAtMaximum() {
        val selection = mutableStateOf(RunSelection(RunSlotKind.MAINTENANCE))
        val plan = lowerPlan(current = 60, firstStage = 31)
        var reassessments = 0
        composeRule.setContent {
            RunSelectionPanel(plan, selection.value, { selection.value = it }, onReassess = { reassessments++ })
        }

        composeRule.onNodeWithTag("stage_selection_picker").performClick()
        composeRule.onNodeWithTag("stage_selection_option_30").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_option_61").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_option_60").performScrollTo().assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_option_31").performScrollTo().performClick()
        composeRule.onNodeWithTag("stage_selection_current_stage").assertTextContains("현재 스테이지 60")
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("이번 러닝: 스테이지 31")
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("12분")
        composeRule.onNodeWithTag("stage_selection_challenge").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_reassess").performClick()
        composeRule.runOnIdle { assertEquals(1, reassessments) }
    }

    @Test
    fun invalidLowerTargetIsNotOfferedAndDoesNotDisplayAGoalOrPace() {
        val plan = lowerPlan()
        val invalid = plan.lowerStageTargets.getValue(5).copy(ladderId = Id(UUID(0, 999)))
        show(
            RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(5)),
            plan.copy(lowerStageTargets = plan.lowerStageTargets + (5 to invalid)),
        )

        composeRule.onNodeWithTag("stage_selection_invalid").assertIsDisplayed()
        composeRule.onNodeWithTag("stage_selection_goal").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_pace").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_picker").assertIsNotEnabled()
    }

    @Test
    fun callbackDoesNotChangeSelectionUntilParentSuppliesIt() {
        val selection = mutableStateOf(RunSelection(RunSlotKind.CHALLENGE))
        val changes = mutableListOf<RunSelection>()
        composeRule.setContent {
            LearnRunTheme {
                RunSelectionPanel(readyPlan(), selection.value, changes::add, onReassess = {})
            }
        }

        composeRule.onNodeWithTag("stage_selection_challenge").assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("도전 대상: 스테이지 6")
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("22분")
        composeRule.onNodeWithTag("stage_selection_to_maintenance").performClick()
        composeRule.runOnIdle { assertEquals(listOf(RunSelection(RunSlotKind.MAINTENANCE)), changes) }
        composeRule.onNodeWithTag("stage_selection_challenge").assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("22분")

        composeRule.runOnIdle { selection.value = changes.single() }
        composeRule.onNodeWithTag("stage_selection_maintenance").assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("20분")
        composeRule.onNodeWithTag("stage_selection_challenge").assertDoesNotExist()
    }

    @Test
    fun higherStageChallengeFromHomeShowsItsTargetGoalAndPace() {
        val changes = mutableListOf<RunSelection>()
        show(RunSelection.challenge(8), readyPlan().copy(challengeTargets = mapOf(8 to higherTarget())), changes::add)

        composeRule.onNodeWithTag("stage_selection_challenge").assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("도전 대상: 스테이지 8")
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("27분")
        composeRule.onNodeWithTag("stage_selection_pace").assertTextContains("7'10\" ~ 7'40\" /km", substring = true)
        composeRule.onNodeWithTag("stage_selection_picker").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_challenge_hint").assertTextContains("다른 스테이지에 도전하려면 홈에서 골라요")
        composeRule
            .onNodeWithTag("stage_selection_to_maintenance")
            .assertTextContains("기록 유지로 바꾸기")
            .performClick()
        composeRule.runOnIdle { assertEquals(listOf(RunSelection(RunSlotKind.MAINTENANCE)), changes) }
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
        // 넘겨받은 기록 도전 칸은 보여 주기만 하므로 눌러도 선택을 바꾸지 않는다.
        composeRule.runOnIdle { assertEquals(emptyList<RunSelection>(), changes) }
    }

    @Test
    fun pendingJudgementAllowsSwitchingBetweenMaintenanceAndChallenge() {
        val plan = readyPlan(Axis.RECORD).copy(judgementPendingRunIds = listOf(Id(UUID(0, 2))))
        val selection = mutableStateOf(RunSelection(RunSlotKind.CHALLENGE))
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
        composeRule.onNodeWithTag("stage_selection_challenge").assertIsEnabled().assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("도전 대상: 스테이지 6")
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("5km · 31분 20초")

        composeRule
            .onNodeWithTag("stage_selection_to_maintenance")
            .assertIsEnabled()
            .performClick()

        composeRule.onNodeWithTag("stage_selection_maintenance").assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("5km · 32분")
        composeRule.runOnIdle {
            assertEquals(listOf(RunSelection(RunSlotKind.MAINTENANCE)), changes)
            assertEquals(listOf(Id(UUID(0, 2))), plan.judgementPendingRunIds)
        }
    }

    @Test
    fun unsupportedLowerSelectionHasNoGoalAndMaintenanceCallbackNormalizesToCurrent() {
        val changes = mutableListOf<RunSelection>()
        show(RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(4)), onSelectionChange = changes::add)

        composeRule.onNodeWithTag("stage_selection_goal").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_invalid").assertIsDisplayed()
        composeRule.onNodeWithTag("stage_selection_challenge").assertDoesNotExist()
        composeRule
            .onNodeWithTag("stage_selection_maintenance")
            .assertIsNotSelected()
            .assertIsEnabled()
            .performClick()
        composeRule.runOnIdle { assertEquals(listOf(RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Current)), changes) }
    }

    @Test
    fun unsupportedIntervalCanBeCorrectedToCurrentMaintenance() {
        val changes = mutableListOf<RunSelection>()
        show(RunSelection(RunSlotKind.INTERVAL), readyPlan().copy(intervalStyle = null), onSelectionChange = changes::add)

        composeRule.onNodeWithTag("stage_selection_goal").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_maintenance").assertIsNotSelected().performClick()
        composeRule.runOnIdle { assertEquals(listOf(RunSelection(RunSlotKind.MAINTENANCE)), changes) }
    }

    @Test
    fun challengeIncomingLowerIntentDisplaysResolvedNextStage() {
        show(RunSelection(RunSlotKind.CHALLENGE, StageSelection.Lower(4)))

        composeRule.onNodeWithTag("stage_selection_challenge").assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("스테이지 6", substring = true)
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

        composeRule.onNodeWithText("최고 스테이지에 도달했어요").assertIsDisplayed()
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
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("스테이지 2", substring = true)
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("120분")
        composeRule.onNodeWithTag("stage_selection_challenge").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_locked").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_reassess").assertIsDisplayed()
    }

    @Test
    fun thirtiethStepOfContinuationLadderKeepsItsActualNumberAndMaintenanceGoal() {
        show(RunSelection(RunSlotKind.MAINTENANCE), maximumPlan())

        composeRule.onNodeWithTag("stage_selection_maintenance").assertIsEnabled().assertIsSelected()
        composeRule.onNodeWithTag("stage_selection_target_stage").assertTextContains("스테이지 60", substring = true)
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
        composeRule.onNodeWithTag("stage_selection_challenge").assertIsNotEnabled()
        composeRule.onNodeWithTag("stage_selection_to_maintenance").assertIsNotEnabled()
    }

    @Test
    fun stalePlanDisablesIntervalToggle() {
        show(RunSelection(RunSlotKind.MAINTENANCE), readyPlan().copy(maintenance = null))

        composeRule.onNodeWithTag("stage_selection_interval").assertIsOff().assertIsNotEnabled()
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
            listOf("goal", "target_stage", "maintenance", "challenge", "interval", "reassess").forEach {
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

    private fun lowerPlan(
        current: Int = 6,
        firstStage: Int = 1,
        axis: Axis = Axis.DURATION,
        firstDurationMs: Long = 720_000L,
    ): TodayRunPlan {
        val calculator = LadderCalculator()
        val ladder =
            calculator.create(
                source = if (firstStage == 1) LadderSource.FIRST_ASSESSMENT else LadderSource.REASSESSMENT,
                axis = axis,
                targetDistanceMeters = if (axis == Axis.RECORD) 5_000.0 else null,
                firstGoal =
                    if (axis == Axis.RECORD) {
                        Goal(axis, distanceMeters = 5_000.0, targetTimeMs = 2_400_000L)
                    } else {
                        Goal(axis, durationMs = firstDurationMs)
                    },
                firstPace = PaceRange(345.0, 375.0),
                firstStageNumber = firstStage,
                basis = LadderBasis(Id(UUID(0, 1)), ladderReservationId = Id(UUID(0, 2)), basisMeasurementId = Id(UUID(0, 3))),
                clock =
                    object : Clock {
                        override fun now(): Instant = Instant.parse("2026-10-19T00:00:00Z")

                        override fun zoneId(): ZoneId = ZoneId.of("Asia/Seoul")
                    },
            )
        val step = requireNotNull(calculator.stepAt(ladder, current))
        val next = calculator.stepAt(ladder, current + 1)
        val maintenance =
            readyPlan(axis).maintenance!!.copy(
                ladderId = ladder.id,
                currentStageNumber = current,
                selectedStageNumber = current,
                goal = step.maintenanceGoal,
                paceRange = step.paceRange,
            )
        return readyPlan(axis).copy(
            currentStageNumber = current,
            ladderId = ladder.id,
            selectableStages = firstStage..current,
            maintenance = maintenance,
            lowerStageTargets =
                (firstStage until current).associateWith { number ->
                    val lower = requireNotNull(calculator.stepAt(ladder, number))
                    maintenance.copy(selectedStageNumber = number, goal = lower.maintenanceGoal, paceRange = lower.paceRange)
                },
            challenge =
                next?.let { ChallengeAvailability.Available(it.stageNumber, it.maintenanceGoal, it.paceRange) }
                    ?: ChallengeAvailability.MaxStageReached,
        )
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
            intervalStyle = IntervalStyle.STANDARD,
        )
    }

    // 홈에서 고른 스테이지 8 기록 도전. 계획이 준 그 단계 목표·페이스를 그대로 보여 줘야 한다.
    private fun higherTarget(): ResolvedRunTarget {
        val goal = Goal(axis = Axis.DURATION, durationMs = 1_620_000L)
        return ResolvedRunTarget(
            kind = RunSlotKind.CHALLENGE,
            axis = Axis.DURATION,
            targetDistanceMeters = null,
            ladderId = Id(UUID(0, 1)),
            currentStageNumber = 5,
            selectedStageNumber = 5,
            challengeStageNumber = 8,
            challengeGoal = goal,
            goal = goal,
            paceRange = PaceRange(fastSecPerKm = 430.0, slowSecPerKm = 460.0),
            intervalStyle = null,
        )
    }
}
