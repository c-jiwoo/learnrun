package com.learnrun.core.designsystem.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 출시 버전은 기기 다크 모드와 관계없이 라이트로 고정한다(S15P31E104-578). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class, qualifiers = "night")
class LearnRunThemeLightLockTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `device dark mode still gets the light color scheme`() {
        var background = Color.Unspecified
        var onBackground = Color.Unspecified
        compose.setContent {
            LearnRunTheme {
                background = MaterialTheme.colorScheme.background
                onBackground = MaterialTheme.colorScheme.onBackground
            }
        }
        compose.waitForIdle()

        assertEquals(LightColors.background, background)
        assertEquals(LightColors.onBackground, onBackground)
    }

    @Test fun `dark palette is still reachable for previews`() {
        var background = Color.Unspecified
        compose.setContent { LearnRunTheme(darkTheme = true) { background = MaterialTheme.colorScheme.background } }
        compose.waitForIdle()

        assertEquals(DarkColors.background, background)
    }
}
