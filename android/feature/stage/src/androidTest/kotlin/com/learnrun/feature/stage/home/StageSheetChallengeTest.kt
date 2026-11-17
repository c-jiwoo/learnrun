package com.learnrun.feature.stage.home

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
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
import java.util.UUID

/** 홈 단계 시트에서 잠긴 스테이지를 골라 그 스테이지 기록 도전을 준비한다(004 FR-019·FR-020, T099). */
@RunWith(AndroidJUnit4::class)
class StageSheetChallengeTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val ladderId = Id(UUID.fromString("00000000-0000-0000-0000-000000000077"))
    private val pace = PaceRange(fastSecPerKm = 455.0, slowSecPerKm = 485.0)
    private val lockedPace = PaceRange(fastSecPerKm = 430.0, slowSecPerKm = 460.0)

    @Test
    fun lockedStageSheetShowsItsOwnChallengeAndStartsWithThatStage() {
        val starts = mutableListOf<Int>()
        var defaultStarts = 0
        show(stage = 8, onStartRun = { defaultStarts++ }, onStartChallenge = { starts += it })

        composeRule.onNodeWithTag("stage_next_kind").assertTextContains("기록 도전", substring = true)
        // 건너뛰는 단계도 "잠김" 알약은 두지 않는다(2026-11-16).
        composeRule.onNodeWithTag("stage_sheet_locked").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("27", substring = true)
        // 목표 아래 페이스와 아래 목표 줄(T174)의 목표 페이스에 같은 범위가 보인다.
        composeRule.onAllNodesWithText("7'10\"", substring = true).onFirst().assertIsDisplayed()
        composeRule.onNodeWithTag("stage_selection_pace").assertTextContains("7'10\"", substring = true)
        composeRule.onNodeWithText("통과하면 스테이지 8까지 한 번에 올라가요").assertIsDisplayed()
        composeRule.onNodeWithTag("stage_start_run").assertTextContains("기록 도전 준비").performClick()

        composeRule.runOnIdle {
            assertEquals(listOf(8), starts)
            assertEquals(0, defaultStarts)
        }
    }

    @Test
    fun nextStageSheetStartsCurrentPlusOneChallengeWithoutLockedBadge() {
        val starts = mutableListOf<Int>()
        show(stage = 6, onStartChallenge = { starts += it })

        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("22", substring = true)
        composeRule.onNodeWithTag("stage_sheet_locked").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_start_run").performClick()

        composeRule.runOnIdle { assertEquals(listOf(6), starts) }
    }

    @Test
    fun currentStageSheetKeepsDefaultStart() {
        val starts = mutableListOf<Int>()
        var defaultStarts = 0
        show(stage = 5, onStartRun = { defaultStarts++ }, onStartChallenge = { starts += it })

        composeRule.onNodeWithTag("stage_start_run").performClick()

        composeRule.runOnIdle {
            assertEquals(1, defaultStarts)
            assertEquals(emptyList<Int>(), starts)
        }
    }

    private fun show(
        stage: Int,
        onStartRun: (Int?) -> Unit = {},
        onStartChallenge: (Int) -> Unit = {},
    ) {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                StageSheet(
                    visible = true,
                    plan = plan(),
                    stage = stage,
                    onClose = {},
                    onStartRun = onStartRun,
                    onStartChallenge = onStartChallenge,
                    onOpenStage = {},
                )
            }
        }
        composeRule.waitForIdle()
    }

    private fun plan(): TodayRunPlan =
        TodayRunPlan(
            version = 1L,
            readiness = StageReadiness.READY,
            axis = Axis.DURATION,
            currentStageNumber = 5,
            ladderId = ladderId,
            weeklyFrequency = 3,
            completedRuns = 0,
            nextSlotIndex = 1,
            defaultKind = RunSlotKind.MAINTENANCE,
            defaultSelection = RunSelection(RunSlotKind.MAINTENANCE),
            selectableStages = 1..5,
            maintenance = target(5, RunSlotKind.MAINTENANCE, minutes(20), pace),
            challenge = ChallengeAvailability.Available(6, minutes(22), pace),
            challengeTargets =
                (6..30).associateWith { stage ->
                    if (stage == 8) {
                        target(8, RunSlotKind.CHALLENGE, minutes(27), lockedPace)
                    } else {
                        target(stage, RunSlotKind.CHALLENGE, minutes(20 + (stage - 5) * 2), pace)
                    }
                },
        )

    private fun target(
        stage: Int,
        kind: RunSlotKind,
        goal: Goal,
        paceRange: PaceRange,
    ) = ResolvedRunTarget(
        kind = kind,
        axis = Axis.DURATION,
        targetDistanceMeters = null,
        ladderId = ladderId,
        currentStageNumber = 5,
        selectedStageNumber = 5,
        challengeStageNumber = stage.takeIf { kind == RunSlotKind.CHALLENGE },
        challengeGoal = goal.takeIf { kind == RunSlotKind.CHALLENGE },
        goal = goal,
        paceRange = paceRange,
    )

    private fun minutes(value: Int) = Goal(axis = Axis.DURATION, durationMs = Duration.ofMinutes(value.toLong()).toMillis())
}
