package com.learnrun.app.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 006 T243: 설정 > 목표·러닝의 음성 안내 다음에 "목표 달성 시 자동 종료" 스위치가 있고 저장값을 보이고 바꾼다(FR-025, 2026-11-17).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class SettingsGoalAutoFinishToggleTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `자동 종료 스위치는 목표·러닝 그룹의 음성 안내 바로 아래에 있다`() {
        val goalRunning = visibleSettingsItems().filter { it.group == SettingsGroup.GOAL_RUNNING }

        assertEquals(SettingsItem.VOICE_GUIDE, goalRunning[goalRunning.indexOf(SettingsItem.GOAL_AUTO_FINISH) - 1])
        assertTrue(SettingsItem.GOAL_AUTO_FINISH.toggle)
    }

    @Test
    fun `켜진 스위치를 끄면 콜백을 한 번 부르고 설명을 보인다`() {
        val changes = mutableListOf<Boolean>()
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                SettingsScreen(onItemClick = {}, goalAutoFinishOn = true, onGoalAutoFinishChange = { changes += it })
            }
        }

        composeRule.onNodeWithText("끄면 직접 끝낼 때까지 기록해요").performScrollTo()
        composeRule
            .onNodeWithContentDescription("목표 달성 시 자동 종료")
            .performScrollTo()
            .assertIsOn()
            .performClick()

        composeRule.runOnIdle { assertEquals(listOf(false), changes) }
    }

    @Test
    fun `저장값이 꺼짐이면 꺼진 스위치를 보인다`() {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                SettingsScreen(onItemClick = {}, goalAutoFinishOn = false)
            }
        }

        composeRule.onNodeWithContentDescription("목표 달성 시 자동 종료").performScrollTo().assertIsOff()
    }
}
