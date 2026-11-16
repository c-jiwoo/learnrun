package com.learnrun.feature.foundation.signup

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.consent.ConsentKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * S15P31E104-611: 2/3 "다음" 연타의 두 번째 탭이 같은 자리의 3/3 "동의하고 시작하기"로 들어가 동의가 처리되지 않는다.
 * S15P31E104-624: 필수 동의 체크를 끄면 "동의하고 시작하기"가 막히고, 선택 동의의 목적·항목·보관은 제목 줄을 눌러야 펼쳐진다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SignupConsentSubmitGuardTest {
    @get:Rule
    val composeRule = createComposeRule()

    private var submits = 0
    private var aiFeedbackAgreed = false

    /** ViewModel처럼 생년월일 "다음"이면 필수 동의를 켠 채 동의 단계로 바꾸고, 동의 제출은 횟수만 센다. */
    private fun show(start: SignupStep) {
        composeRule.setContent {
            var state by remember { mutableStateOf(SignupUiState(step = start, documents = DOCUMENTS)) }
            aiFeedbackAgreed = state.aiFeedbackAgreed
            val actions =
                SignupActions(
                    submitBirthDate = { state = state.copy(step = SignupStep.CONSENT, aiFeedbackAgreed = true) },
                    setAiFeedbackAgreed = { state = state.copy(aiFeedbackAgreed = it) },
                    setTrainingAgreed = { state = state.copy(trainingAgreed = it) },
                    submitConsent = { submits++ },
                )
            LearnRunTheme(darkTheme = false) { SignupContent(state, actions) }
        }
    }

    private fun toConsent() {
        show(SignupStep.BIRTH_DATE)
        composeRule.onNodeWithTag(SignupTestTags.NEXT).performClick()
        composeRule.onNodeWithTag(SignupConsentTestTags.STEP).assertExists()
        composeRule.mainClock.advanceTimeBy(CONSENT_SUBMIT_GUARD_MILLIS)
    }

    @Test
    fun `2단계에서 다음을 두 번 빠르게 누르면 동의가 제출되지 않는다`() {
        show(SignupStep.BIRTH_DATE)
        composeRule.mainClock.autoAdvance = false

        composeRule.onNodeWithTag(SignupTestTags.NEXT).performClick()
        // 첫 탭으로 동의 단계가 그려진 다음 프레임에 두 번째 탭이 같은 자리 키로 들어온다.
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithTag(SignupConsentTestTags.STEP).assertExists()
        composeRule.onNodeWithTag(SignupConsentTestTags.SUBMIT).performClick()
        composeRule.mainClock.advanceTimeByFrame()

        assertEquals(0, submits)
    }

    @Test
    fun `3단계를 보고 누르면 동의가 제출된다`() {
        toConsent()
        assertTrue(aiFeedbackAgreed)

        composeRule.onNodeWithTag(SignupConsentTestTags.SUBMIT).performClick()
        composeRule.waitForIdle()

        assertEquals(1, submits)
    }

    @Test
    fun `필수 동의 체크를 끄면 동의하고 시작하기가 막히고 다시 켜면 풀린다`() {
        toConsent()

        composeRule.onNodeWithTag(SignupConsentTestTags.checkbox(ConsentKind.AI_FEEDBACK)).performClick()
        composeRule.waitForIdle()
        assertFalse(aiFeedbackAgreed)
        composeRule.onNodeWithTag(SignupConsentTestTags.SUBMIT).assertIsNotEnabled().performClick()
        composeRule.waitForIdle()
        assertEquals(0, submits)

        composeRule.onNodeWithTag(SignupConsentTestTags.checkbox(ConsentKind.AI_FEEDBACK)).performClick()
        composeRule.onNodeWithTag(SignupConsentTestTags.SUBMIT).assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertEquals(1, submits)
    }

    @Test
    fun `선택 동의의 목적·항목·보관은 제목 줄을 누르면 펼쳐지고 상태를 알린다`() {
        toConsent()
        val header = composeRule.onNodeWithTag(SignupConsentTestTags.TRAINING_HEADER)
        composeRule.onNodeWithTag(SignupConsentTestTags.TRAINING_TERMS).assertDoesNotExist()
        header.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "접힘"))
        header.assert(SemanticsMatcher.keyIsDefined(SemanticsActions.Expand))

        header.performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(SignupConsentTestTags.TRAINING_TERMS, useUnmergedTree = true).assertExists()
        header.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "펼쳐짐"))
        header.assert(SemanticsMatcher.keyIsDefined(SemanticsActions.Collapse))
    }

    @Test
    fun `펼친 전문이나 카드 본문을 눌러도 선택 동의가 접히지 않는다`() {
        toConsent()
        composeRule.onNodeWithTag(SignupConsentTestTags.TRAINING_HEADER).performScrollTo().performClick()
        composeRule.onNodeWithTag(SignupConsentTestTags.TERMS).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("학습 활용 고지 본문").performScrollTo().performClick()
        composeRule.onNodeWithTag(SignupConsentTestTags.TRAINING_TERMS, useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(SignupConsentTestTags.TRAINING_TERMS, useUnmergedTree = true).assertExists()
    }

    @Test
    fun `스크린리더에서 선택 동의 스위치와 펼치기가 따로 잡힌다`() {
        toConsent()
        composeRule
            .onNodeWithTag(SignupConsentTestTags.checkbox(ConsentKind.TRAINING))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.ToggleableState))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick))
        composeRule
            .onNodeWithTag(SignupConsentTestTags.TRAINING_HEADER)
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ToggleableState))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsActions.Expand))

        composeRule
            .onNodeWithTag(SignupConsentTestTags.checkbox(ConsentKind.TRAINING))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        composeRule
            .onNodeWithTag(SignupConsentTestTags.checkbox(ConsentKind.TRAINING))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On))
        composeRule.onNodeWithTag(SignupConsentTestTags.TRAINING_TERMS).assertDoesNotExist()
    }

    @Test
    fun `스위치를 눌러도 선택 동의가 펼쳐지지 않는다`() {
        toConsent()
        composeRule.onNodeWithTag(SignupConsentTestTags.checkbox(ConsentKind.TRAINING)).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(SignupConsentTestTags.TRAINING_TERMS).assertDoesNotExist()
    }

    @Test
    fun `전문을 펼치면 링크가 접기로 바뀐다`() {
        toConsent()
        composeRule.onNodeWithText("전문 보기").assertExists()

        composeRule.onNodeWithTag(SignupConsentTestTags.TERMS).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("접기").assertExists()
        composeRule.onNodeWithText("전문 보기").assertDoesNotExist()
    }

    private companion object {
        val DOCUMENTS =
            listOf(
                ConsentDocument(ConsentKind.AI_FEEDBACK, "v1", "AI 피드백 고지 본문", requiredForSignup = true),
                ConsentDocument(ConsentKind.TRAINING, "v1", "학습 활용 고지 본문", requiredForSignup = false),
            )
    }
}
