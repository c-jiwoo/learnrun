package com.learnrun.app.navigation

import androidx.activity.ComponentActivity
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 세션이 없으면 가입 화면에서 시작하고, 로그인 중에 세션이 사라지면 가입 화면으로 돌아간다(US1 AS3).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class SessionGateNavigationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var signedIn by mutableStateOf(false)

    private fun setShell() {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(
                    hasValidMeasurement = false,
                    signedIn = signedIn,
                    signupScreen = { onFinished ->
                        Button(onClick = { onFinished(true) }, modifier = Modifier.testTag(SIGNUP)) { Text("가입") }
                    },
                )
            }
        }
    }

    @Test
    fun `세션이 없으면 하단 탭 없이 가입 화면에서 시작한다`() {
        setShell()

        composeRule.onNodeWithTag(SIGNUP).assertIsDisplayed()
        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.STAGE)).assertDoesNotExist()
    }

    @Test
    fun `새 계정 가입을 마치면 온보딩 자리로 가고 로그아웃하면 가입 화면으로 돌아간다`() {
        setShell()

        composeRule.onNodeWithTag(SIGNUP).performClick()
        composeRule.runOnIdle { signedIn = true }
        composeRule.onNodeWithTag(NavigationTestTags.PLACEHOLDER).assertIsDisplayed()
        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.SETTINGS)).assertDoesNotExist()

        composeRule.runOnIdle { signedIn = false }
        composeRule.onNodeWithTag(SIGNUP).assertIsDisplayed()
    }

    @Test
    fun `로그아웃하면 기록 탭에 보관했던 이전 계정의 화면을 복원하지 않는다`() {
        lateinit var nav: androidx.navigation.NavHostController
        signedIn = true
        composeRule.setContent {
            nav = androidx.navigation.compose.rememberNavController()
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(
                    signedIn = signedIn,
                    navController = nav,
                    signupScreen = { finished ->
                        Button(onClick = {
                            signedIn = true
                            finished(false)
                        }, modifier = Modifier.testTag(SIGNUP)) { Text("로그인") }
                    },
                    accountScreen = { _, _, _ -> Text("이전 계정 화면", Modifier.testTag("previous-account")) },
                )
            }
        }
        composeRule.runOnIdle {
            nav.navigate(LearnRunRoutes.RECORDS)
            nav.navigate(LearnRunRoutes.settingsItem(com.learnrun.app.settings.SettingsItem.PROFILE))
        }
        composeRule.onNodeWithTag("previous-account").assertIsDisplayed()
        composeRule.runOnIdle { nav.navigateToTab(TopLevelDestination.SETTINGS) }
        composeRule.runOnIdle { signedIn = false }
        composeRule.onNodeWithTag(SIGNUP).performClick()
        composeRule.runOnIdle { nav.navigateToTab(TopLevelDestination.RECORDS) }
        composeRule.onNodeWithTag("previous-account").assertDoesNotExist()
        composeRule.runOnIdle {
            org.junit.Assert.assertEquals(com.learnrun.feature.records.navigation.RecordsDestinations.LIST, nav.currentDestination?.route)
        }
    }

    private companion object {
        const val SIGNUP = "test_signup"
    }
}
