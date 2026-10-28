package com.learnrun.app.navigation

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import com.learnrun.app.settings.SettingsItem
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.feedback.AiFeedbackConsentNotice
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 009 AI 미동의 안내는 앱의 기존 개인정보·동의 설정으로 이동한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class FeedbackConsentNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    // 돌아온 뒤 안내를 접는지는 FeedbackAiSourceTest가 동의 상태로 확인한다. 여기서는 이동과 복귀 경로만 본다.
    @Test fun `결과의 설정 열기는 개인정보 동의 설정으로 이동하고 뒤로 가면 결과 화면으로 돌아온다`() {
        lateinit var nav: NavHostController
        compose.setContent {
            nav = rememberNavController()
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(
                    navController = nav,
                    resultScreen = { _, _, _, _, _, openConsent -> AiFeedbackConsentNotice(openConsent) },
                )
            }
        }
        compose.runOnUiThread { nav.navigate(LearnRunRoutes.runResult("00900000-0000-4000-8000-000000000276")) }
        compose.onNodeWithText("설정에서 AI 피드백을 켤 수 있어요").assertExists()
        compose.onNodeWithText("설정 열기").performClick()
        compose.runOnIdle {
            assertEquals(LearnRunRoutes.settingsItem(SettingsItem.CONSENT), nav.currentDestination?.route)
        }
        compose.runOnUiThread { nav.popBackStack() }
        compose.runOnIdle { assertEquals(LearnRunRoutes.RUN_RESULT, nav.currentDestination?.route) }
    }
}
