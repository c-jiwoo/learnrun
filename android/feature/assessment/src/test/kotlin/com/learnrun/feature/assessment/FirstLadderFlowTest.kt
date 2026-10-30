package com.learnrun.feature.assessment

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.feature.assessment.recommend.LadderRecommendScreen
import com.learnrun.feature.assessment.recommend.LadderRecommendUiState
import com.learnrun.feature.assessment.result.AssessmentResultScreen
import com.learnrun.feature.assessment.result.AssessmentResultTestTags
import com.learnrun.feature.assessment.result.AssessmentResultUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T036: 측정 결과(측정값 셋·체감 강도 5단계)와 첫 측정 사다리 제안 화면(US2 AS1~AS5, FR-011~014).
 * 선택 뒤 StageState 저장은 AssessmentRepositoryFirstTest, 004 홈의 1단계 표시는 004 홈 구현 뒤 T065에서 본다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FirstLadderFlowTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val valid =
        AssessmentResultUiState.Valid(
            sustainedMs = 20 * 60_000L,
            distanceMeters = 2_857.1,
            comfortablePaceSecPerKm = 420.0,
            selectedExertion = null,
            saving = false,
        )

    @Test
    fun resultShowsThreeValuesAndFiveExertionFaces() {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                AssessmentResultScreen(state = valid, onExertionSelected = {}, onNext = {}, onRetry = {}, onRetrySave = {})
            }
        }

        composeRule.onNodeWithText("버틴 시간").assertIsDisplayed()
        composeRule.onNodeWithText("20:00").assertIsDisplayed()
        composeRule.onNodeWithText("2.86").assertIsDisplayed()
        composeRule.onNodeWithText("20분 동안 쉬지 않고 달렸어요").assertIsDisplayed()
        composeRule.onNodeWithText("7'00\"").assertIsDisplayed()
        listOf("거뜬해요", "괜찮아요", "적당해요", "힘들어요", "한계예요").forEach {
            composeRule.onNodeWithText(it, substring = true).performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun nextIsDisabledUntilExertionIsChosen() {
        val chosen = mutableListOf<Int>()
        var next = 0
        composeRule.setContent {
            var state by remember { mutableStateOf(valid) }
            LearnRunTheme(darkTheme = false) {
                AssessmentResultScreen(
                    state = state,
                    onExertionSelected = {
                        chosen += it
                        state = state.copy(selectedExertion = it)
                    },
                    onNext = { next++ },
                    onRetry = {},
                    onRetrySave = {},
                )
            }
        }

        composeRule.onNodeWithTag(AssessmentResultTestTags.NEXT).performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithText("적당해요", substring = true).performScrollTo().performClick()
        composeRule
            .onNodeWithTag(AssessmentResultTestTags.NEXT)
            .performScrollTo()
            .assertIsEnabled()
            .performClick()

        assertEquals(listOf(3), chosen)
        assertEquals(1, next)
    }

    @Test
    fun recommendShowsFirstGoalReasonAndPaceAndLetsChoose() {
        val chosen = mutableListOf<LadderChoice>()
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
        composeRule.setContent { LearnRunTheme(darkTheme = false) { LadderRecommendScreen(state = state, onChoose = { chosen += it }) } }

        composeRule.onNodeWithText("추천 시작 스테이지").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("스테이지 1 · 16분 이어 달리기").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("20분을 쉬지 않고 달렸으니 16분부터 시작해요").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("6'45\" ~ 7'15\"", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("이 스테이지로 시작").performScrollTo().performClick()
        // "조금 쉽게 시작"은 확인 화면을 한 번 거친다. 되돌리면 다시 제안 화면이다.
        composeRule.onNodeWithText("조금 쉽게 시작").performScrollTo().performClick()
        composeRule.onNodeWithText("스테이지 1 · 14분 이어 달리기").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("기본 16분으로 되돌리기").performScrollTo().performClick()
        composeRule.onNodeWithText("조금 쉽게 시작").performScrollTo().performClick()
        composeRule.onNodeWithText("14분으로 시작").performScrollTo().performClick()

        assertEquals(listOf(LadderChoice.DEFAULT, LadderChoice.EASIER), chosen)
    }
}
