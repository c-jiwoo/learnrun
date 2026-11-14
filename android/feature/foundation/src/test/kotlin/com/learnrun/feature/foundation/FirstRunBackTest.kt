package com.learnrun.feature.foundation

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.foundation.battery.BatteryGuideScreen
import com.learnrun.feature.foundation.permission.PermissionFlowScreen
import com.learnrun.feature.foundation.permission.PermissionFlowStep
import com.learnrun.feature.foundation.signup.SignupActions
import com.learnrun.feature.foundation.signup.SignupContent
import com.learnrun.feature.foundation.signup.SignupStep
import com.learnrun.feature.foundation.signup.SignupUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 019 FR-010: 첫 실행 흐름 화면의 시스템 뒤로가기는 화면 안 뒤로 키와 같은 곳으로 간다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FirstRunBackTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var dispatcher: OnBackPressedDispatcher
    private var backs = 0

    private fun show(content: @Composable () -> Unit) {
        composeRule.setContent {
            dispatcher = requireNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            LearnRunTheme(darkTheme = false) { content() }
        }
    }

    private fun pressBack() {
        composeRule.runOnUiThread { dispatcher.onBackPressed() }
        composeRule.waitForIdle()
    }

    @Test
    fun `가입 생년월일 단계에서 시스템 뒤로가기는 앞 단계로 간다`() {
        show { SignupContent(SignupUiState(step = SignupStep.BIRTH_DATE), SignupActions(back = { backs++ })) }

        pressBack()

        assertEquals(1, backs)
    }

    @Test
    fun `가입 처리 중에는 시스템 뒤로가기로도 앞 단계로 가지 않는다`() {
        show { SignupContent(SignupUiState(step = SignupStep.CONSENT, busy = true), SignupActions(back = { backs++ })) }

        pressBack()

        assertEquals(0, backs)
    }

    @Test
    fun `가입 로그인 단계는 시스템 뒤로가기를 가로채지 않는다`() {
        show { SignupContent(SignupUiState(step = SignupStep.LOGIN), SignupActions(back = { backs++ })) }

        composeRule.runOnIdle { assertFalse(dispatcher.hasEnabledCallbacks()) }
    }

    @Test
    fun `권한 안내 시스템 뒤로가기는 onBack으로 간다`() {
        show {
            PermissionFlowScreen(
                step = PermissionFlowStep.EXPLAIN,
                onContinue = {},
                onBackgroundConfirm = {},
                onSkipBackground = {},
                onRetryLocation = {},
                onOpenSettings = {},
                onNextFromDenied = {},
                onBack = { backs++ },
            )
        }

        pressBack()

        assertEquals(1, backs)
    }

    @Test
    fun `배터리 안내 시스템 뒤로가기는 onBack으로 간다`() {
        show {
            BatteryGuideScreen(
                samsung = false,
                finishing = false,
                settingsUnavailable = false,
                onOpenBatterySettings = {},
                onOpenAppDetails = {},
                onDone = {},
                onSkip = {},
                onBack = { backs++ },
            )
        }

        pressBack()

        assertEquals(1, backs)
    }
}
