package com.learnrun.feature.stage.nextgoal

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// T157: FR-010·FR-039·FR-040, US6-5·7. 다음 목표 정하기의 입력·미리보기·중간 목표 선택·긴 휴식 실력 재기·"시작".
@RunWith(AndroidJUnit4::class)
class NextGoalScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val calls = mutableListOf<String>()

    @Test
    fun previewShowsFirstStageJourneyGoalAndStageCountAndStarts() {
        val preview = previewJourney()
        show(NextGoalUiState(loading = false, fixedText = "30", finalText = "5.5", preview = preview, shownPreview = preview))

        composeRule.onNodeWithTag("next_goal_fixed").assertTextContains("30", substring = true)
        composeRule.onNodeWithTag("next_goal_preview_kind").performScrollTo().assertTextContains("늘리기 30분")
        composeRule.onNodeWithTag("next_goal_preview_first").assertTextContains("30분 동안 4.03km")
        composeRule.onNodeWithTag("next_goal_preview_goal").assertTextContains("30분 동안 5.5km")
        composeRule.onNodeWithTag("next_goal_preview_stages").assertTextContains("17단계")
        composeRule.onNodeWithTag("next_goal_intermediate").assertDoesNotExist()
        composeRule.onNodeWithTag("next_goal_long_break").assertDoesNotExist()
        composeRule
            .onNodeWithTag("next_goal_start")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        composeRule.runOnIdle { assertEquals(listOf("start"), calls) }
    }

    @Test
    fun intermediateGoalPickerDefaultsToLargestAndReportsChoice() {
        val preview = previewJourney(intermediate = true)
        show(
            NextGoalUiState(
                loading = false,
                fixedText = "30",
                finalText = "6",
                preview = preview,
                shownPreview = preview,
                selectedIntermediate = preview.intermediateOptions.lastIndex,
            ),
        )

        composeRule.onNodeWithTag("next_goal_preview_goal").performScrollTo().assertTextContains("30분 동안 5km")
        composeRule.onNodeWithTag("next_goal_intermediate").performScrollTo().assertTextContains("30분 동안 6km", substring = true)
        composeRule.onNodeWithTag("next_goal_intermediate_2").assertIsSelected()
        composeRule.onNodeWithTag("next_goal_intermediate_0").performScrollTo().performClick()
        composeRule.runOnIdle { assertEquals(listOf("intermediate 0"), calls) }
    }

    @Test
    fun longBreakOffersReassessmentInsideTheScreen() {
        val preview = previewJourney()
        show(NextGoalUiState(loading = false, fixedText = "30", preview = preview, shownPreview = preview, longBreak = true))

        composeRule.onNodeWithTag("next_goal_long_break").assertIsDisplayed()
        composeRule.onNodeWithTag("next_goal_reassess").performClick()
        composeRule.onNodeWithTag("next_goal_start").performScrollTo().assertIsEnabled()
        composeRule.runOnIdle { assertEquals(listOf("reassess"), calls) }
    }

    @Test
    fun remeasuredRunHidesReassessmentPrompt() {
        val preview = previewJourney()
        show(
            NextGoalUiState(
                loading = false,
                fixedText = "30",
                preview = preview,
                shownPreview = preview,
                longBreak = true,
                remeasured = true,
            ),
        )

        composeRule.onNodeWithTag("next_goal_remeasured").assertIsDisplayed()
        composeRule.onNodeWithTag("next_goal_reassess").assertDoesNotExist()
    }

    @Test
    fun inputsReportChangesAndInvalidInputBlocksStart() {
        val state = mutableStateOf(NextGoalUiState(loading = false, fixedText = "30"))
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                NextGoalScreen(
                    state = state.value,
                    onBack = {},
                    onReassess = {},
                    onAxisChange = { calls += "axis $it" },
                    onFixedChange = { calls += "fixed $it" },
                    onFinalChange = { calls += "final $it" },
                    onSelectIntermediate = {},
                    onStart = { calls += "start" },
                    onRetry = {},
                )
            }
        }

        composeRule.onNodeWithTag("next_goal_axis_distance").performClick()
        composeRule.onNodeWithTag("next_goal_fixed").performTextReplacement("45")
        composeRule.onNodeWithTag("next_goal_final").performTextReplacement("8")
        composeRule.runOnIdle {
            assertEquals(listOf("axis ${Axis.DISTANCE}", "fixed 45", "final 8"), calls)
            state.value = state.value.copy(inputError = NextGoalInputError.FIXED_INVALID)
        }
        composeRule.onNodeWithTag("next_goal_preview").assertDoesNotExist()
        composeRule.onNodeWithTag("next_goal_start").performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun outOfRangeGoalShowsLimitWithoutRetry() {
        show(NextGoalUiState(loading = false, fixedText = "200", error = NextGoalError.OUT_OF_RANGE))

        composeRule.onNodeWithTag("next_goal_error").assertTextContains("120분", substring = true)
        composeRule.onNodeWithTag("next_goal_retry").assertDoesNotExist()
        composeRule.onNodeWithTag("next_goal_start").performScrollTo().assertIsNotEnabled()
    }

    private fun show(state: NextGoalUiState) {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                NextGoalScreen(
                    state = state,
                    onBack = { calls += "back" },
                    onReassess = { calls += "reassess" },
                    onAxisChange = { calls += "axis $it" },
                    onFixedChange = { calls += "fixed $it" },
                    onFinalChange = { calls += "final $it" },
                    onSelectIntermediate = { calls += "intermediate $it" },
                    onStart = { calls += "start" },
                    onRetry = { calls += "retry" },
                )
            }
        }
    }
}
