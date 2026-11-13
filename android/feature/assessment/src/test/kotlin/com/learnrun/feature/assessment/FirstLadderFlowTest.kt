package com.learnrun.feature.assessment

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.stage.JourneyGoalRange
import com.learnrun.core.domain.stage.JourneyGoalSteps
import com.learnrun.core.domain.stage.JourneyGoalUnit
import com.learnrun.feature.assessment.recommend.LadderRecommendScreen
import com.learnrun.feature.assessment.recommend.LadderRecommendTestTags
import com.learnrun.feature.assessment.recommend.LadderRecommendUiState
import com.learnrun.feature.assessment.result.AssessmentResultScreen
import com.learnrun.feature.assessment.result.AssessmentResultTestTags
import com.learnrun.feature.assessment.result.AssessmentResultUiState
import com.learnrun.feature.assessment.result.ResultProblem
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

    // 004가 지금 측정값으로 첫 여정을 풀지 못하면 다음 대신 이유와 "다시 재기"만 준다.
    @Test
    fun resultWithoutJourneyOffersOnlyRetryMeasurement() {
        var retried = 0
        val state = valid.copy(selectedExertion = 3, problem = ResultProblem.JOURNEY_UNAVAILABLE)
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                AssessmentResultScreen(state = state, onExertionSelected = {}, onNext = {}, onRetry = { retried++ }, onRetrySave = {})
            }
        }

        composeRule.onNodeWithText("여정을 정할 수 없어요", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(AssessmentResultTestTags.NEXT).assertDoesNotExist()
        composeRule.onNodeWithTag(AssessmentResultTestTags.RETRY_MEASURE).performScrollTo().performClick()
        assertEquals(1, retried)
    }

    // T096: 체감 강도 뒤 첫 여정 화면은 1단계 목표·이유·페이스와 "시작" 하나만 준다. "조금 쉽게"와 확인 화면은 없다(US2 AS2·AS8).
    @Test
    fun recommendShowsFirstGoalReasonAndPaceAndOnlyStart() {
        var started = 0
        val state =
            LadderRecommendUiState.Ready(
                kind = JourneyKind.HOLD,
                firstGoal = Goal(Axis.DURATION, durationMs = 9 * 60_000L),
                reason = "10분을 쉬지 않고 달렸으니 9분부터 늘려 가요",
                pace = PaceRange(405.0, 435.0),
                intermediateOptions = emptyList(),
                selectedIntermediate = null,
                finalGoal = Goal(Axis.DURATION, durationMs = 30 * 60_000L),
                reassessment = false,
                applyAxis = Axis.DURATION,
                applyGoal = Goal(Axis.DURATION, durationMs = 30 * 60_000L),
                choosing = false,
            )
        composeRule.setContent { LearnRunTheme(darkTheme = false) { LadderRecommendScreen(state = state, onStart = { started++ }) } }

        composeRule.onNodeWithText("추천 시작 스테이지 · 버티기 여정").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("스테이지 1 · 쉬지 않고 9분").performScrollTo().assertIsDisplayed()
        // 30단계로 최종 목표에 닿으면 중간 목표 선택은 보이지 않는다.
        composeRule.onNodeWithTag(LadderRecommendTestTags.INTERMEDIATE).assertDoesNotExist()
        composeRule.onNodeWithText("10분을 쉬지 않고 달렸으니 9분부터 늘려 가요").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("6'45\" ~ 7'15\"", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("조금 쉽게", substring = true).assertDoesNotExist()
        composeRule.onNodeWithTag(LadderRecommendTestTags.START).performScrollTo().performClick()

        assertEquals(1, started)
    }

    // S15P31E104-589: 여정 목표(4.2km)와 1단계(3.86km)의 관계는 늘 보이지 않고, 조절기 +/−를 누를 때만 잠깐 보인다(QA F39).
    @Test
    fun stepperPressBrieflyShowsJourneyGoalAndFirstStageRelation() {
        val extend = { meters: Double -> Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = meters) }
        val range = JourneyGoalRange(extend(3_900.0), extend(6_200.0), JourneyGoalUnit.TENTH_KM)
        val steps = requireNotNull(JourneyGoalSteps.of(JourneyKind.EXTEND, extend(4_200.0), range, extend(4_200.0)))
        var state by mutableStateOf(
            LadderRecommendUiState.Ready(
                kind = JourneyKind.EXTEND,
                firstGoal = extend(3_860.0),
                reason = "30분 동안 3.86km부터 늘려 가요",
                pace = PaceRange(450.0, 480.0),
                intermediateOptions = listOf(extend(4_200.0)),
                selectedIntermediate = extend(4_200.0),
                finalGoal = extend(4_200.0),
                reassessment = false,
                applyAxis = Axis.DURATION,
                applyGoal = extend(4_200.0),
                choosing = false,
                goalSteps = steps,
            ),
        )
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                LadderRecommendScreen(state = state, onStart = {}, onStepGoal = { state = state.copy(selectedIntermediate = it) })
            }
        }
        composeRule.onNodeWithTag(LadderRecommendTestTags.GOAL_RELATION).assertDoesNotExist()

        // 4.2km에서 + 한 번이면 4.5km다. 안내가 사라지기 전에 확인하려고 시계를 직접 넘긴다.
        composeRule.onNodeWithTag("${LadderRecommendTestTags.GOAL_STEP}_plus").performScrollTo()
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag("${LadderRecommendTestTags.GOAL_STEP}_plus").performClick()
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.onNodeWithTag(LadderRecommendTestTags.GOAL_RELATION).assertTextEquals("최종 목표 4.5km · 스테이지 1은 3.86km부터")

        // 몇 초 뒤 사라진다.
        composeRule.mainClock.advanceTimeBy(3_000)
        composeRule.onNodeWithTag(LadderRecommendTestTags.GOAL_RELATION).assertDoesNotExist()
    }

    @Test
    fun holdJourneyHasNoGoalRelation() {
        val state =
            LadderRecommendUiState.Ready(
                kind = JourneyKind.HOLD,
                firstGoal = Goal(Axis.DURATION, durationMs = 9 * 60_000L),
                reason = "10분을 쉬지 않고 달렸으니 9분부터 늘려 가요",
                pace = PaceRange(405.0, 435.0),
                intermediateOptions = emptyList(),
                selectedIntermediate = null,
                finalGoal = Goal(Axis.DURATION, durationMs = 30 * 60_000L),
                reassessment = false,
                applyAxis = Axis.DURATION,
                applyGoal = Goal(Axis.DURATION, durationMs = 30 * 60_000L),
                choosing = false,
            )
        composeRule.setContent { LearnRunTheme(darkTheme = false) { LadderRecommendScreen(state = state, onStart = {}) } }

        composeRule.onNodeWithTag(LadderRecommendTestTags.GOAL_RELATION).assertDoesNotExist()
    }

    // T125: 30단계로 최종 목표에 못 닿으면 중간 목표 후보를 보이고 기본은 가장 어려운 값이며, 고른 값을 넘긴다(FR-024, US2 AS10).
    @Test
    fun recommendShowsIntermediateGoalsWithHardestSelectedAndPassesChoice() {
        val five = Goal(Axis.DURATION, durationMs = 5 * 60_000L)
        val ten = Goal(Axis.DURATION, durationMs = 10 * 60_000L)
        var picked: Goal? = null
        val state =
            LadderRecommendUiState.Ready(
                kind = JourneyKind.HOLD,
                firstGoal = Goal(Axis.DURATION, durationMs = 2 * 60_000L + 42_000L),
                reason = "3분을 쉬지 않고 달렸으니 2분 42초부터 늘려 가요",
                pace = PaceRange(405.0, 435.0),
                intermediateOptions = listOf(five, ten),
                selectedIntermediate = ten,
                finalGoal = Goal(Axis.DURATION, durationMs = 30 * 60_000L),
                reassessment = false,
                applyAxis = Axis.DURATION,
                applyGoal = Goal(Axis.DURATION, durationMs = 30 * 60_000L),
                choosing = false,
            )
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                LadderRecommendScreen(state = state, onStart = {}, onSelectIntermediate = { picked = it })
            }
        }

        composeRule.onNodeWithText("이번 여정의 중간 목표").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("최종 목표 쉬지 않고 30분까지", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(LadderRecommendTestTags.intermediateOption(1)).performScrollTo().assertIsSelected()
        composeRule.onNodeWithTag(LadderRecommendTestTags.intermediateOption(0)).performScrollTo().assertIsNotSelected()
        composeRule.onNodeWithText("쉬지 않고 5분").performScrollTo().performClick()

        assertEquals(five, picked)
    }
}
