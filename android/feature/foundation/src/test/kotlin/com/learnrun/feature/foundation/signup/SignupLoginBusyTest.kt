package com.learnrun.feature.foundation.signup

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** S15P31E104-669: Google 로그인 중에는 스피너 없이 키만 막고, 키는 누르기 전 자리에 그대로 있다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SignupLoginBusyTest {
    @get:Rule
    val composeRule = createComposeRule()

    private var signIns = 0

    @Test
    fun `로그인 중에는 스피너가 없고 Google 키는 막힌 채 같은 자리에 있다`() {
        var state by mutableStateOf(SignupUiState())
        composeRule.setContent {
            val actions =
                SignupActions(
                    signInWithGoogle = {
                        signIns++
                        state = state.copy(busy = true)
                    },
                )
            LearnRunTheme(darkTheme = false) { SignupContent(state, actions) }
        }
        val google = composeRule.onNodeWithTag(SignupTestTags.GOOGLE_BUTTON)
        google.assertIsEnabled()
        val before = google.getBoundsInRoot()

        google.performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(SignupTestTags.BUSY).assertDoesNotExist()
        google.assertIsNotEnabled()
        assertEquals(before, google.getBoundsInRoot())
        google.performClick()
        assertEquals(1, signIns)
    }
}
