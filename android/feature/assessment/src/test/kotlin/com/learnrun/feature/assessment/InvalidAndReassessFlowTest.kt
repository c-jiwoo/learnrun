package com.learnrun.feature.assessment

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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

        composeRule.onNodeWithText("저장하지 못했어요").performScrollTo().assertIsDisplayed()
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
        // 2026-11-16: 팁은 "10분 이상 달려요 / 걸어도 괜찮아요 / 편한 속도로 달려요" 세 줄이고 잠금 안내 줄은 없다.
        listOf("10분 이상 달려요", "걸어도 괜찮아요", "편한 속도로 달려요").forEach {
            composeRule.onNodeWithText(it).performScrollTo().assertIsDisplayed()
        }
        composeRule.onNodeWithText("스테이지는 잠겨 있어요", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("얼마나 힘들었나요?").assertDoesNotExist()
        composeRule.onNodeWithText("다음").assertDoesNotExist()
        composeRule.onNodeWithTag(InvalidResultTestTags.RETRY).performScrollTo().performClick()
        assertEquals(1, retried)
    }

    // S15P31E104-576: 이유는 제목 한 줄이고 그 아래 설명 문단은 없다. 모든 무효 사유에 같다(FR-017 개정).
    @Test
    fun invalidHasNoExplanationParagraphUnderTitle() {
        val cases =
            listOf(
                InvalidReason.SHORT_MOVING_TIME to InvalidTip.RUN_LONGER,
                InvalidReason.SHORT_DISTANCE to InvalidTip.RUN_FARTHER,
                InvalidReason.POOR_GPS to InvalidTip.OPEN_SKY,
                InvalidReason.PERMISSION_REVOKED to InvalidTip.ENABLE_PERMISSION,
            )
        var state by mutableStateOf(
            AssessmentResultUiState.Invalid(
                cases.first().first,
                InvalidAdvice(1, cases.first().first, emphasis = false, tip = cases.first().second),
            ),
        )
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                AssessmentResultScreen(state = state, onExertionSelected = {}, onNext = {}, onRetry = {}, onRetrySave = {})
            }
        }
        cases.forEach { (reason, tip) ->
            composeRule.runOnIdle { state = AssessmentResultUiState.Invalid(reason, InvalidAdvice(1, reason, emphasis = false, tip = tip)) }
            composeRule.onNodeWithText("이 기록으로는 시작 스테이지를 정하지 않아요", substring = true).assertDoesNotExist()
            composeRule.onNodeWithText("실력을 잴 수", substring = true).assertDoesNotExist()
            composeRule.onNodeWithText("믿기 어려워요", substring = true).assertDoesNotExist()
        }
    }

    @Test
    fun poorGpsAsksForBetterSignal() {
        setInvalid(
            AssessmentResultUiState.Invalid(
                reason = InvalidReason.POOR_GPS,
                advice = InvalidAdvice(1, InvalidReason.POOR_GPS, emphasis = false, tip = InvalidTip.OPEN_SKY),
            ),
        )

        composeRule.onNodeWithText("위치 신호가 약해\n기록이 튀었어요").assertIsDisplayed()
        listOf("하늘이 트인 공원이나 강변에서 달려요", "'위치 잡힘'이 뜬 뒤 출발해요", "휴대폰은 가방보다 몸에 가까이 두세요").forEach {
            composeRule.onNodeWithText(it).performScrollTo().assertIsDisplayed()
        }
    }

    // 2026-11-16: 위치 권한이 꺼졌으면 "'항상 허용'으로 두세요"와 "'위치 잡힘'" 두 줄만 둔다. "권한을 켜고 다시 재요"는 버튼과 같은 말이라 없다.
    @Test
    fun permissionRevokedShowsTwoTips() {
        setInvalid(
            AssessmentResultUiState.Invalid(
                reason = InvalidReason.PERMISSION_REVOKED,
                advice = InvalidAdvice(1, InvalidReason.PERMISSION_REVOKED, emphasis = false, tip = InvalidTip.ENABLE_PERMISSION),
            ),
        )

        composeRule.onNodeWithText("위치 권한은 '항상 허용'으로 두세요").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("'위치 잡힘'이 뜬 뒤 출발해요").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("위치 권한을 켜고", substring = true).assertDoesNotExist()
    }

    @Test
    fun threeInvalidInARowEmphasizesWalkingIsNotStop() {
        setInvalid(
            AssessmentResultUiState.Invalid(
                reason = InvalidReason.SHORT_DISTANCE,
                advice = InvalidAdvice(3, InvalidReason.SHORT_DISTANCE, emphasis = true, tip = InvalidTip.WALKING_IS_NOT_STOP),
            ),
        )

        // 2026-11-16: 연속 횟수 줄은 없고 첫 팁만 바꿔 굵게 보인다.
        composeRule.onNodeWithText("3번 이어서", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("힘들면 걸어도 되니 10분 동안 서지 마세요").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("'위치 잡힘'이 뜬 뒤 출발해요").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("편한 속도로 달려요").performScrollTo().assertIsDisplayed()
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

        composeRule.onNodeWithTag(LadderRecommendTestTags.START).performScrollTo().performClick()
        composeRule.onNodeWithTag(LadderRecommendTestTags.KEEP).performScrollTo().performClick()
        composeRule.onNodeWithText("새 여정 시작", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("지금 여정 계속", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("새 여정으로 다시 시작할까요?").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("새 여정은 스테이지 1부터 시작해요. 지금까지의 기록은 그대로 남아요").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("적용할 목표", substring = true).assertDoesNotExist()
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

        composeRule.onNodeWithText("지금은 스테이지 7 수준이에요").assertIsDisplayed()
        composeRule.onNodeWithText("현재 스테이지는 그대로예요").assertIsDisplayed()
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

    @Test
    fun firstProposalHasOnlyStart() {
        composeRule.setContent {
            LearnRunTheme(
                darkTheme = false,
            ) { LadderRecommendScreen(state = proposal(reassessment = false), onStart = {}) }
        }

        composeRule.onNodeWithTag(LadderRecommendTestTags.START).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("여정 시작", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("조금 쉽게", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("선택 후 다음 러닝부터 적용", substring = true).assertDoesNotExist()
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
