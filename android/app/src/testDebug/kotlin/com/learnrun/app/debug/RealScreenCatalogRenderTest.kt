package com.learnrun.app.debug

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.learnrun.app.R
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.foundation.consent.ConsentTestTags
import com.learnrun.feature.tracking.settings.VoiceGuidanceSettings
import com.learnrun.prototype.PrototypeState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// debug 화면 갤러리의 실제 화면 묶음. 모든 상태를 하나씩 그려 예외 없이 그려지는지만 본다(스크린샷은 남기지 않는다).
// Robolectric 4.17은 SDK 37을 아직 지원하지 않아 SDK 36으로 돌린다. HiltAndroidApp 없이 그리려고 기본 Application을 쓴다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class RealScreenCatalogRenderTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `실제 화면 묶음의 모든 상태가 예외 없이 그려진다`() {
        val voiceGuidance = VoiceGuidanceSettings(composeRule.activity.applicationContext, scope)
        val states =
            realScreenGroups(voiceGuidance).flatMap { group ->
                val groupTitle = composeRule.activity.getString(group.title)
                group.screens.flatMap { screen ->
                    val screenTitle = composeRule.activity.getString(screen.title)
                    screen.states.map { state -> "$groupTitle / $screenTitle / ${state.name}" to state }
                }
            }
        assertTrue(states.isNotEmpty())

        var current by mutableStateOf<PrototypeState?>(null)
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                // 상태마다 composition을 새로 만든다. 이전 상태의 remember·ViewModel은 여기서 정리된다.
                key(current) { current?.content?.invoke {} }
            }
        }
        states.forEach { (name, state) ->
            try {
                current = state
                composeRule.waitForIdle()
            } catch (error: Throwable) {
                throw AssertionError("$name 상태를 그리지 못했다", error)
            }
        }
        current = null
        composeRule.waitForIdle()
    }

    @Test
    fun `동의 관리 철회 확인 시트 상태는 시트를 열어 둔다`() {
        val voiceGuidance = VoiceGuidanceSettings(composeRule.activity.applicationContext, scope)
        val consent =
            realScreenGroups(voiceGuidance)
                .single { it.title == R.string.debug_screens_group_settings }
                .screens
                .single { it.title == R.string.debug_screens_consent_settings }
                .states
                .single { it.name == "철회 확인 시트" }
        composeRule.setContent { LearnRunTheme(darkTheme = false) { consent.content {} } }

        composeRule.onNodeWithTag(ConsentTestTags.CONFIRM_WITHDRAW).assertIsDisplayed()
    }
}
