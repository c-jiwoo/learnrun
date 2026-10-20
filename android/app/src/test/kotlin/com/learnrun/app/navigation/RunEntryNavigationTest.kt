package com.learnrun.app.navigation

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 006 달리기 화면 진입: 진행 중 달리기가 있을 때만 달리기 화면으로 보내고, 없어지면 빠져나온다(FR-004·FR-005).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class RunEntryNavigationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var runRequested by mutableStateOf(false)
    private var openRunSignal by mutableIntStateOf(0)

    private fun setShell() {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(
                    hasValidMeasurement = true,
                    runScreen = { Text("달리기", modifier = Modifier.testTag(RUN)) },
                    runRequested = runRequested,
                    openRunSignal = openRunSignal,
                )
            }
        }
    }

    @Test
    fun `진행 중 달리기가 없으면 알림 진입 신호가 와도 달리기 화면으로 가지 않는다`() {
        setShell()
        composeRule.runOnIdle { openRunSignal = 1 }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(RUN).assertDoesNotExist()
        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.STAGE)).assertIsDisplayed()
    }

    @Test
    fun `달리기가 생기면 달리기 화면으로 가고 끝나면 빠져나온다`() {
        setShell()
        composeRule.runOnIdle { runRequested = true }
        composeRule.onNodeWithTag(RUN).assertIsDisplayed()

        composeRule.runOnIdle { runRequested = false }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(RUN).assertDoesNotExist()
        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.STAGE)).assertIsDisplayed()
    }

    private companion object {
        const val RUN = "test_run_screen"
    }
}
