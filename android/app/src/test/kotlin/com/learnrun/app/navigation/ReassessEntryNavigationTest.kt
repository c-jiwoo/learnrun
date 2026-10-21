package com.learnrun.app.navigation

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.navigation.compose.rememberNavController
import com.learnrun.app.R
import com.learnrun.app.settings.SettingsItem
import com.learnrun.app.settings.SettingsTestTags
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 003 T058: 설정 "목표·달리기"의 "실력 재기"와 나의 기록에서 재측정으로 들어가 005 측정 모드 시작 화면으로 이어 간다(FR-018).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class ReassessEntryNavigationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var currentRoute: () -> String? = { null }

    private fun setShell() {
        val reader = FakeTodayRunPlanReader(readyStagePlan())
        composeRule.setContent {
            val navController = rememberNavController()
            currentRoute = { navController.currentDestination?.route }
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(
                    todayRunPlanReader = reader,
                    navController = navController,
                )
            }
        }
    }

    @Test
    fun `설정의 실력 재기는 측정 모드 시작 화면으로 간다`() {
        setShell()

        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.SETTINGS)).performClick()
        composeRule.onNodeWithTag(SettingsTestTags.item(SettingsItem.MEASUREMENT)).performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(LearnRunRoutes.REASSESSMENT_START, currentRoute())
        composeRule.onNodeWithText(composeRule.activity.getString(R.string.reassessment_start_title)).assertIsDisplayed()
    }

    @Test
    fun `나의 기록의 실력 재기도 측정 모드 시작 화면으로 간다`() {
        setShell()

        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.RECORDS)).performClick()
        composeRule.onNodeWithTag(NavigationTestTags.RECORDS_REASSESS).performClick()
        composeRule.waitForIdle()

        assertEquals(LearnRunRoutes.REASSESSMENT_START, currentRoute())
    }

    @Test
    fun `측정 모드 시작 화면에서 뒤로 가면 실력 재기 진입을 거치지 않고 설정으로 돌아간다`() {
        setShell()

        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.SETTINGS)).performClick()
        composeRule.onNodeWithTag(SettingsTestTags.item(SettingsItem.MEASUREMENT)).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()

        assertEquals(LearnRunRoutes.SETTINGS, currentRoute())
    }
}
