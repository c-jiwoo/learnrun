package com.learnrun.feature.stage.selection

import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.JourneyKind
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 2026-11-11 S15P31E104-529: 러닝 시간은 시간만, 단계 목표는 "목표 거리"·"목표 기록" 줄에 둔다. */
@RunWith(AndroidJUnit4::class)
class StageGoalRowsTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val pace = PaceRange(486.0, 516.0)

    private fun show(
        goal: Goal,
        kind: JourneyKind?,
    ) = composeRule.setContent { LearnRunTheme { StageGoalRows(goal, pace, kind) } }

    @Test
    fun extendShowsDurationOnlyAndTargetDistanceRow() {
        show(Goal(Axis.DURATION, durationMs = 30 * 60_000L, distanceMeters = 3_590.0), JourneyKind.EXTEND)
        composeRule.onNodeWithText("러닝 시간").assertExists()
        composeRule.onNodeWithTag("stage_selection_goal").assertTextEquals("30분")
        composeRule.onNodeWithText("목표 거리").assertExists()
        composeRule.onNodeWithTag(TARGET_TAG).assertTextEquals("3.59km")
        composeRule.onNodeWithText("예상 거리").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_expected").assertDoesNotExist()
    }

    @Test
    fun reduceShowsDistanceOnlyAndTargetRecordRow() {
        show(Goal(Axis.DISTANCE, distanceMeters = 5_000.0, targetTimeMs = 36 * 60_000L), JourneyKind.REDUCE)
        composeRule.onNodeWithText("러닝 거리").assertExists()
        composeRule.onNodeWithTag("stage_selection_goal").assertTextEquals("5km")
        composeRule.onNodeWithText("목표 기록").assertExists()
        composeRule.onNodeWithTag(TARGET_TAG).assertTextEquals("36분")
    }

    @Test
    fun durationOnlyGoalKeepsExpectedDistance() {
        show(Goal(Axis.DURATION, durationMs = 30 * 60_000L), null)
        composeRule.onNodeWithTag("stage_selection_goal").assertTextEquals("30분")
        composeRule.onNodeWithText("예상 거리").assertExists()
        composeRule.onNodeWithTag("stage_selection_expected").assertExists()
        composeRule.onNodeWithTag(TARGET_TAG).assertDoesNotExist()
    }

    @Test
    fun holdKeepsGoalSentenceEvenWithDurationAndDistance() {
        show(Goal(Axis.DURATION, durationMs = 30 * 60_000L, distanceMeters = 3_590.0), JourneyKind.HOLD)
        composeRule.onNodeWithTag(TARGET_TAG).assertDoesNotExist()
        composeRule.onNodeWithText("목표 거리").assertDoesNotExist()
    }

    @Test
    fun recordGoalHasNoTargetOrExpectedRow() {
        show(Goal(Axis.RECORD, distanceMeters = 5_000.0, targetTimeMs = 36 * 60_000L), null)
        composeRule.onNodeWithText("목표 기록").assertExists()
        composeRule.onNodeWithTag(TARGET_TAG).assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_expected").assertDoesNotExist()
    }

    @Test
    fun distanceOnlyGoalKeepsExpectedTime() {
        show(Goal(Axis.DISTANCE, distanceMeters = 5_000.0), null)
        composeRule.onNodeWithTag("stage_selection_goal").assertTextEquals("5km")
        composeRule.onNodeWithText("예상 시간").assertExists()
        composeRule.onNodeWithTag(TARGET_TAG).assertDoesNotExist()
    }
}
