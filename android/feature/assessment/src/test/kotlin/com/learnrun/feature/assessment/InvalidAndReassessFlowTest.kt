package com.learnrun.feature.assessment

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.assessment.model.InvalidAdvice
import com.learnrun.core.domain.assessment.model.InvalidReason
import com.learnrun.core.domain.assessment.model.InvalidTip
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.feature.assessment.level.ReassessmentLevelScreen
import com.learnrun.feature.assessment.level.ReassessmentLevelTestTags
import com.learnrun.feature.assessment.level.ReassessmentLevelUiState
import com.learnrun.feature.assessment.recommend.LadderRecommendScreen
import com.learnrun.feature.assessment.recommend.LadderRecommendTestTags
import com.learnrun.feature.assessment.recommend.LadderRecommendUiState
import com.learnrun.feature.assessment.result.AssessmentResultScreen
import com.learnrun.feature.assessment.result.AssessmentResultUiState
import com.learnrun.feature.assessment.result.InvalidResultTestTags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
        composeRule.onNodeWithText("걸어서라도 10분 동안 멈추지 말아요", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("달리기 1분·걷기 1분", substring = true).assertDoesNotExist()
    }

    // T110·T115: 재측정 새 여정 제안은 "새 여정 시작"·"지금 여정 계속" 두 키다. "새로 짜기"·"지금 스테이지 유지"·다음 러닝부터 적용 안내는 없다.
    @Test
    fun reassessProposalHasStartNewJourneyAndKeepCurrent() {
        var started = 0
        var kept = 0
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                LadderRecommendScreen(state = proposal(reassessment = true), onStart = { started++ }, onKeepCurrent = { kept++ })
            }
        }

        composeRule.onNodeWithTag(LadderRecommendTestTags.START).performClick()
        composeRule.onNodeWithTag(LadderRecommendTestTags.KEEP).performClick()
        composeRule.onNodeWithText("새 여정 시작", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("지금 여정 계속", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("바로 1단계부터 달려요", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("새로 짜기", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("지금 스테이지 유지").assertDoesNotExist()
        composeRule.onNodeWithText("다음 러닝부터 적용", substring = true).assertDoesNotExist()
        assertEquals(1, started)
        assertEquals(1, kept)
    }

    // T110: 재측정이 지금 여정 1단계 이상이면 수준만 알려 주고 스테이지는 그대로다(US3 AS4).
    @Test
    fun levelScreenShowsCurrentLevelOnly() {
        var confirmed = 0
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                ReassessmentLevelScreen(state = ReassessmentLevelUiState.Ready(7), onConfirm = { confirmed++ })
            }
        }

        composeRule.onNodeWithText("지금은 7단계 수준이에요").assertIsDisplayed()
        composeRule.onNodeWithText("스테이지는 바뀌지 않아요", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("새 여정 시작").assertDoesNotExist()
        composeRule.onNodeWithTag(ReassessmentLevelTestTags.CONFIRM).performClick()
        assertEquals(1, confirmed)
    }

    @Test
    fun firstProposalHasNoKeepCurrent() {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) { LadderRecommendScreen(state = proposal(reassessment = false), onStart = {}) }
        }

        composeRule.onNodeWithTag(LadderRecommendTestTags.KEEP).assertDoesNotExist()
    }

    // S15P31E104-587: 재측정 제안은 버튼이 둘이라 고정 영역이 크다. 작은 화면에서도 두 키가 스크롤 없이 보인다.
    @Test
    fun reassessProposalPinsBothKeysOnSmallScreen() {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                LadderRecommendScreen(
                    state = proposal(reassessment = true),
                    onStart = {},
                    onKeepCurrent = {},
                    modifier = Modifier.size(360.dp, 640.dp),
                )
            }
        }

        composeRule.onNodeWithTag(LadderRecommendTestTags.START).assertIsDisplayed()
        composeRule.onNodeWithTag(LadderRecommendTestTags.KEEP).assertIsDisplayed()
    }

    // S15P31E104-587: 큰 글꼴의 낮은 화면(가로 화면 높이)에서 고정 버튼 영역이 화면을 다 차지하지 않는다. 내용과 두 키 모두 스크롤하면 닿는다.
    @Test
    fun pinnedKeysLeaveRoomForContentWithLargeFontInLandscape() {
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = LARGE_FONT_SCALE)) {
                LearnRunTheme(darkTheme = false) {
                    LadderRecommendScreen(
                        state = proposal(reassessment = true),
                        onStart = {},
                        onKeepCurrent = {},
                        modifier = Modifier.size(640.dp, 220.dp),
                    )
                }
            }
        }

        // 고정 버튼 영역(맨 위가 '시작' 키)은 화면 높이의 절반 아래에서 시작한다. 위 절반은 내용이 쓴다.
        val root = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        val start = composeRule.onNodeWithTag(LadderRecommendTestTags.START).fetchSemanticsNode().boundsInRoot
        assertTrue("시작 키 위치 ${start.top}, 화면 높이 ${root.height}", start.top >= root.top + root.height / 2 - 1f)
        composeRule.onNodeWithText("3km를 20분에 달렸으니", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(LadderRecommendTestTags.START).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(LadderRecommendTestTags.KEEP).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun firstProposalHasOnlyStart() {
        composeRule.setContent {
            LearnRunTheme(
                darkTheme = false,
            ) { LadderRecommendScreen(state = proposal(reassessment = false), onStart = {}) }
        }

        composeRule.onNodeWithTag(LadderRecommendTestTags.START).assertIsDisplayed()
        composeRule.onNodeWithText("시작", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("조금 쉽게", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("선택 후 다음 러닝부터 적용", substring = true).assertDoesNotExist()
    }

    private companion object {
        const val LARGE_FONT_SCALE = 2f
    }

    private fun proposal(reassessment: Boolean) =
        LadderRecommendUiState.Ready(
            kind = JourneyKind.EXTEND,
            firstGoal = Goal(Axis.DURATION, durationMs = 30 * 60_000L, distanceMeters = 3_970.0),
            reason = "3km를 20분에 달렸으니 30분 동안 3.97km부터 시작해요",
            pace = PaceRange(438.0, 468.0),
            intermediateOptions = emptyList(),
            selectedIntermediate = null,
            finalGoal = Goal(Axis.DURATION, durationMs = 30 * 60_000L),
            reassessment = reassessment,
            applyAxis = Axis.DURATION,
            applyGoal = Goal(Axis.DURATION, durationMs = 30 * 60_000L),
            choosing = false,
        )
}
