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
import com.learnrun.core.domain.stage.JourneyGoalSteps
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
        // 제목은 "실력 측정을 마쳤어요" 하나이고 "실력 측정 완료" 알약과 체감 강도 설명은 두지 않는다(2026-11-16).
        composeRule.onNodeWithText("실력 측정을 마쳤어요").assertIsDisplayed()
        composeRule.onNodeWithText("실력 측정 완료").assertDoesNotExist()
        composeRule.onNodeWithText("얼마나 힘들었나요?").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("체감 강도를 골라야", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("7'00\"").assertIsDisplayed()
        listOf("거뜬해요", "괜찮아요", "적당해요", "힘들어요", "한계예요").forEach {
            composeRule.onNodeWithText(it, substring = true).performScrollTo().assertIsDisplayed()
        }
        composeRule.onNodeWithText("+10 XP").assertExists()
    }

    // S15P31E104-588: 같은 날 다른 측정이 측정 XP를 받았으면 적립되지 않는 "+10 XP"를 보이지 않는다.
    @Test
    fun resultHidesXpWhenMeasurementEarnsNone() {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                AssessmentResultScreen(
                    state = valid.copy(earnsXp = false),
                    onExertionSelected = {},
                    onNext = {},
                    onRetry = {},
                    onRetrySave = {},
                )
            }
        }

        composeRule.onNodeWithText("20:00").assertIsDisplayed()
        composeRule.onNodeWithText("+10 XP").assertDoesNotExist()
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

    // T096: 체감 강도 뒤 첫 여정 화면은 스테이지 1 목표·페이스와 "여정 시작" 하나만 준다. "조금 쉽게"와 확인 화면은 없다(US2 AS2·AS8).
    // 2026-11-16: 카드 머리는 "추천 시작 스테이지"만, 추천 이유 한 줄과 가운데 페이스·"여기서 시작해요"는 두지 않는다.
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

        composeRule.onNodeWithText("추천 시작 스테이지").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("버티기 여정", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("여기서 시작해요").assertDoesNotExist()
        composeRule.onNodeWithText("스테이지 1 · 쉬지 않고 9분").performScrollTo().assertIsDisplayed()
        // 30단계로 최종 목표에 닿으면 중간 목표 선택은 보이지 않는다.
        composeRule.onNodeWithTag(LadderRecommendTestTags.INTERMEDIATE).assertDoesNotExist()
        composeRule.onNodeWithText("10분을 쉬지 않고 달렸으니 9분부터 늘려 가요").assertDoesNotExist()
        composeRule.onNodeWithText("6'45\" ~ 7'15\"", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("가운데", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("여정 시작").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("조금 쉽게", substring = true).assertDoesNotExist()
        composeRule.onNodeWithTag(LadderRecommendTestTags.START).performScrollTo().performClick()

        assertEquals(1, started)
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
        composeRule.onNodeWithText("최종 목표 쉬지 않고 30분은 이번 여정에서 닿기 어려워요").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(LadderRecommendTestTags.intermediateOption(1)).performScrollTo().assertIsSelected()
        composeRule.onNodeWithTag(LadderRecommendTestTags.intermediateOption(0)).performScrollTo().assertIsNotSelected()
        composeRule.onNodeWithText("쉬지 않고 5분").performScrollTo().performClick()

        assertEquals(five, picked)
    }

    // S15P31E104-614: 넣은 최종 목표가 스테이지 1보다 쉬워 바꿨으면 조절기 위 경고 자리에 이유를 한 줄로 보인다.
    // 2026-11-16부터 바꾼 값은 조절기가 보여 문장에는 쓰지 않는다.
    @Test
    fun recommendShowsEasierNoticeWhenFinalGoalIsEasierThanFirstStage() {
        val extend = { meters: Double -> Goal(Axis.DURATION, durationMs = 20 * 60_000L, distanceMeters = meters) }
        setJourneyGoal(JourneyKind.EXTEND, first = extend(1_800.0), final = extend(1_500.0), candidate = extend(2_300.0), easier = true)

        composeRule.onNodeWithText("넣은 목표가 스테이지 1보다 쉬워서 바꿨어요").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("닿기 어려워요", substring = true).assertDoesNotExist()
    }

    @Test
    fun recommendShowsEasierNoticeWithRecordForReduce() {
        val reduce = { minutes: Long -> Goal(Axis.DISTANCE, distanceMeters = 5_000.0, targetTimeMs = minutes * 60_000L) }
        setJourneyGoal(JourneyKind.REDUCE, first = reduce(30), final = reduce(32), candidate = reduce(27), easier = true)

        composeRule.onNodeWithText("넣은 목표가 스테이지 1보다 쉬워서 바꿨어요").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun recommendHidesEasierNoticeOtherwise() {
        val extend = { meters: Double -> Goal(Axis.DURATION, durationMs = 20 * 60_000L, distanceMeters = meters) }
        setJourneyGoal(JourneyKind.EXTEND, first = extend(1_800.0), final = extend(2_300.0), candidate = extend(2_300.0), easier = false)

        composeRule.onNodeWithTag(LadderRecommendTestTags.INTERMEDIATE).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("보다 쉬워서", substring = true).assertDoesNotExist()
    }

    private fun setJourneyGoal(
        kind: JourneyKind,
        first: Goal,
        final: Goal,
        candidate: Goal,
        easier: Boolean,
    ) {
        val state =
            LadderRecommendUiState.Ready(
                kind = kind,
                firstGoal = first,
                reason = "이유",
                pace = PaceRange(405.0, 435.0),
                intermediateOptions = listOf(candidate),
                selectedIntermediate = candidate,
                finalGoal = final,
                reassessment = false,
                applyAxis = first.axis,
                applyGoal = final,
                choosing = false,
                easierNotice = easier,
                goalSteps = JourneyGoalSteps.of(kind, candidate, null, final),
            )
        composeRule.setContent { LearnRunTheme(darkTheme = false) { LadderRecommendScreen(state = state, onStart = {}) } }
    }
}
