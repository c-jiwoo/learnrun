package com.learnrun.app.navigation

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 012 T058: 하루 한 번 알림을 누르면 돌아보기가 있든 없든 005 달리기 시작 화면으로 간다(FR-018). 진행 중 달리기가 있으면 그쪽이 먼저다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class PreRunReminderEntryTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var runRequested by mutableStateOf(false)
    private var openPreRunSignal by mutableIntStateOf(0)
    private lateinit var navController: NavHostController

    private fun setShell() {
        composeRule.setContent {
            navController = rememberNavController()
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(
                    hasValidMeasurement = true,
                    navController = navController,
                    runRequested = runRequested,
                    openPreRunSignal = openPreRunSignal,
                )
            }
        }
    }

    @Test
    fun `알림 진입 신호가 오면 005 시작 화면으로 간다`() {
        setShell()
        composeRule.waitForIdle()
        assertNotEquals(LearnRunRoutes.STAGE_RUN_START, navController.currentDestination?.route)

        composeRule.runOnIdle { openPreRunSignal = 1 }
        composeRule.waitForIdle()

        assertEquals(LearnRunRoutes.STAGE_RUN_START, navController.currentDestination?.route)
    }

    @Test
    fun `처음 열 때 신호가 0이면 움직이지 않는다`() {
        setShell()
        composeRule.waitForIdle()

        assertNotEquals(LearnRunRoutes.STAGE_RUN_START, navController.currentDestination?.route)
    }
}
