package com.learnrun.feature.foundation.signup

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** S15P31E104-611: 2/3 "다음" 연타의 두 번째 탭이 같은 자리의 3/3 "동의하고 시작하기"로 들어가 동의가 처리되지 않는다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SignupConsentSubmitGuardTest {
    @get:Rule
    val composeRule = createComposeRule()

    private var submits = 0
    private var aiFeedbackAgreed = false

    /** ViewModel처럼 생년월일 "다음"이면 동의 단계로 바꾸고, 동의 제출은 횟수만 센다. */
    private fun show(start: SignupStep) {
        composeRule.setContent {
            var state by remember { mutableStateOf(SignupUiState(step = start)) }
            val actions =
                SignupActions(
                    submitBirthDate = { state = state.copy(step = SignupStep.CONSENT) },
                    setAiFeedbackAgreed = { aiFeedbackAgreed = it },
                    submitConsent = { submits++ },
                )
            LearnRunTheme(darkTheme = false) { SignupContent(state, actions) }
        }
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
        assertFalse(aiFeedbackAgreed)
    }

    @Test
    fun `3단계를 보고 누르면 동의가 제출된다`() {
        show(SignupStep.BIRTH_DATE)
        composeRule.onNodeWithTag(SignupTestTags.NEXT).performClick()
        composeRule.onNodeWithTag(SignupConsentTestTags.STEP).assertExists()

        composeRule.mainClock.advanceTimeBy(CONSENT_SUBMIT_GUARD_MILLIS)
        composeRule.onNodeWithTag(SignupConsentTestTags.SUBMIT).performClick()
        composeRule.waitForIdle()

        assertEquals(1, submits)
        assertTrue(aiFeedbackAgreed)
    }
}
