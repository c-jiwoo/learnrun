package com.learnrun.feature.assessment

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.assessment.model.InvalidAdvice
import com.learnrun.core.domain.assessment.model.InvalidReason
import com.learnrun.core.domain.assessment.model.InvalidTip
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.feature.assessment.recommend.LadderRecommendScreen
import com.learnrun.feature.assessment.recommend.LadderRecommendTestTags
import com.learnrun.feature.assessment.recommend.LadderRecommendUiState
import com.learnrun.feature.assessment.reselect.ReselectionNotice
import com.learnrun.feature.assessment.result.AssessmentResultScreen
import com.learnrun.feature.assessment.result.AssessmentResultUiState
import com.learnrun.feature.assessment.result.InvalidResultTestTags
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T051: 무효 결과(FR-017·021), 재측정 제안(FR-019), 예약 취소 뒤 재선택 안내(FR-020, US3 AS8).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class InvalidAndReassessFlowTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun setInvalid(
        state: AssessmentResultUiState.Invalid,
        onRetry: () -> Unit = {},
    ) {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                AssessmentResultScreen(state = state, onExertionSelected = {}, onNext = {}, onRetry = onRetry, onRetrySave = {})
            }
        }
    }

    @Test
    fun failedSaveRetriesStorageInsteadOfStartingAnotherMeasurement() {
        var starts = 0
        var saves = 0
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                AssessmentResultScreen(
                    state =
                        AssessmentResultUiState.Invalid(
                            InvalidReason.SHORT_DISTANCE,
                            InvalidAdvice(1, InvalidReason.SHORT_DISTANCE, false, InvalidTip.RUN_FARTHER),
                            saveFailed = true,
                        ),
                    onExertionSelected = {},
                    onNext = {},
                    onRetry = { starts++ },
                    onRetrySave = { saves++ },
                )
            }
        }

        composeRule.onNodeWithText("지금은 저장하지 못했어요", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("저장 다시 시도").performScrollTo().performClick()
        assertEquals(1, saves)
        assertEquals(0, starts)
        composeRule.onNodeWithText("다시 재기").assertDoesNotExist()
    }

    @Test
    fun invalidShowsReasonSolutionAndOnlyRetry() {
        var retried = 0
        setInvalid(
            AssessmentResultUiState.Invalid(
                reason = InvalidReason.SHORT_MOVING_TIME,
                advice = InvalidAdvice(1, InvalidReason.SHORT_MOVING_TIME, emphasis = false, tip = InvalidTip.RUN_LONGER),
            ),
            onRetry = { retried++ },
        )

        composeRule.onNodeWithText("달린 시간이 10분이 안 돼요").assertIsDisplayed()
        composeRule.onNodeWithText("10분 이상 달려요", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("얼마나 힘들었나요?").assertDoesNotExist()
        composeRule.onNodeWithText("다음").assertDoesNotExist()
        composeRule.onNodeWithTag(InvalidResultTestTags.RETRY).performScrollTo().performClick()
        assertEquals(1, retried)
    }

    @Test
    fun poorGpsAsksForBetterSignal() {
        setInvalid(
            AssessmentResultUiState.Invalid(
                reason = InvalidReason.POOR_GPS,
                advice = InvalidAdvice(1, InvalidReason.POOR_GPS, emphasis = false, tip = InvalidTip.OPEN_SKY),
            ),
        )

        composeRule.onNodeWithText("하늘이 트인 공원이나 강변에서 달려요").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun threeInvalidInARowEmphasizesWalkingIsNotStop() {
        setInvalid(
            AssessmentResultUiState.Invalid(
                reason = InvalidReason.SHORT_DISTANCE,
                advice = InvalidAdvice(3, InvalidReason.SHORT_DISTANCE, emphasis = true, tip = InvalidTip.WALKING_IS_NOT_STOP),
            ),
        )

        composeRule.onNodeWithText("3번 이어서", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("걷기는 멈춤이 아니에요", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("달리기 1분·걷기 1분", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun reassessProposalShowsApplyGoalAndThreeChoices() {
        val chosen = mutableListOf<LadderChoice>()
        val state =
            LadderRecommendUiState.Ready(
                firstGoal = Goal(Axis.DURATION, durationMs = 16 * 60_000L),
                easierGoal = Goal(Axis.DURATION, durationMs = 14 * 60_000L),
                reason = "20분을 쉬지 않고 달렸으니 16분부터 시작해요",
                pace = PaceRange(405.0, 435.0),
                reassessment = true,
                applyAxis = Axis.DURATION,
                applyGoal = Goal(Axis.DURATION, durationMs = 30 * 60_000L),
                choosing = false,
            )
        composeRule.setContent { LearnRunTheme(darkTheme = false) { LadderRecommendScreen(state = state, onChoose = { chosen += it }) } }

        composeRule.onNodeWithText("선택 후 다음 러닝부터 적용", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("이어 달리는 시간 30분", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(LadderRecommendTestTags.DEFAULT).performScrollTo().performClick()
        composeRule.onNodeWithTag(LadderRecommendTestTags.EASIER).performScrollTo().performClick()
        composeRule.onNodeWithTag(LadderRecommendTestTags.KEEP).performScrollTo().performClick()
        assertEquals(2, composeRule.onAllNodesWithText("새로 짜기", substring = true).fetchSemanticsNodes().size)
        assertEquals(listOf(LadderChoice.DEFAULT, LadderChoice.EASIER, LadderChoice.KEEP), chosen)
    }

    @Test
    fun firstProposalHasNoKeepChoice() {
        val state =
            LadderRecommendUiState.Ready(
                firstGoal = Goal(Axis.DURATION, durationMs = 16 * 60_000L),
                easierGoal = Goal(Axis.DURATION, durationMs = 14 * 60_000L),
                reason = "20분을 쉬지 않고 달렸으니 16분부터 시작해요",
                pace = PaceRange(405.0, 435.0),
                reassessment = false,
                applyAxis = Axis.DURATION,
                applyGoal = null,
                choosing = false,
            )
        composeRule.setContent { LearnRunTheme(darkTheme = false) { LadderRecommendScreen(state = state, onChoose = {}) } }

        composeRule.onNodeWithTag(LadderRecommendTestTags.KEEP).assertDoesNotExist()
        composeRule.onNodeWithText("선택 후 다음 러닝부터 적용", substring = true).assertDoesNotExist()
    }

    @Test
    fun reselectionNoticeGoesToNewProposal() {
        var reselected = 0
        composeRule.setContent { LearnRunTheme(darkTheme = false) { ReselectionNotice(onReselect = { reselected++ }) } }

        composeRule.onNodeWithText("목표가 바뀌어 예약한 새 스테이지 구성을 취소했어요. 바뀐 목표로 다시 골라요").assertIsDisplayed()
        composeRule.onNodeWithText("다시 고르기").performClick()
        assertEquals(1, reselected)
    }
}
