package com.learnrun.feature.foundation.battery

import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.fixtures.fake.FakePermissionStateProvider
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.feature.foundation.R
import com.learnrun.feature.foundation.permission.PermissionSettingsSection
import com.learnrun.feature.foundation.permission.PermissionSettingsTestTags
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.ZoneId

// T126. 설정 화면 실행은 가짜 launcher가 받아 적기만 한다.
@RunWith(AndroidJUnit4::class)
class BatteryGuideTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val provider = FakePermissionStateProvider(FixedClock(Instant.parse("2026-10-19T00:00:00Z"), ZoneId.of("Asia/Seoul")))
    private val launched = mutableListOf<BatterySettingsTarget>()
    private var finished = 0

    private fun string(
        @StringRes id: Int,
    ) = composeRule.activity.getString(id)

    private fun setGuide(
        manufacturer: String,
        opens: Boolean = true,
    ) {
        val viewModel = BatteryGuideViewModel(provider, manufacturer)
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                BatteryGuideRoute(
                    viewModel = viewModel,
                    onFinished = { finished++ },
                    launcherFactory = {
                        BatterySettingsLauncher {
                            launched += it
                            opens
                        }
                    },
                )
            }
        }
    }

    // 일반 기기: 왜 필요한지와 배터리 최적화 설정 링크(US3 AS1).
    @Test
    fun generalGuideShowsReasonAndSettingsLink() {
        setGuide(manufacturer = "Google")

        composeRule.onNodeWithText(string(R.string.battery_guide_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.battery_guide_reason)).assertIsDisplayed()
        composeRule.onNodeWithTag(BatteryGuideTestTags.SAMSUNG).assertDoesNotExist()

        composeRule.onNodeWithTag(BatteryGuideTestTags.OPEN_BATTERY_SETTINGS).performScrollTo().performClick()
        composeRule.runOnIdle { assertEquals(listOf(BatterySettingsTarget.BATTERY_OPTIMIZATION), launched) }
    }

    // 삼성 기기는 절전 예외 절차를 더 보여 준다.
    @Test
    fun samsungGuideAddsSleepingAppsSteps() {
        setGuide(manufacturer = "samsung")

        composeRule.onNodeWithTag(BatteryGuideTestTags.SAMSUNG).performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag(BatteryGuideTestTags.OPEN_APP_DETAILS).performScrollTo().performClick()
        composeRule.runOnIdle { assertEquals(listOf(BatterySettingsTarget.APP_DETAILS), launched) }
    }

    // "나중에"로 건너뛰면 본 것으로 저장하고, 설정 "기록이 끊겨요"에서 다시 연다.
    @Test
    fun laterSavesSeenAndSettingsReopensGuide() {
        var showGuide by mutableStateOf(true)
        // 다시 열 때마다 새 ViewModel을 쓴다(설정에서 들어온 route와 같다).
        var guide by mutableStateOf(BatteryGuideViewModel(provider, "Google"))
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                if (showGuide) {
                    BatteryGuideRoute(
                        viewModel = guide,
                        onFinished = {
                            finished++
                            showGuide = false
                        },
                        launcherFactory = {
                            BatterySettingsLauncher {
                                launched += it
                                true
                            }
                        },
                    )
                } else {
                    PermissionSettingsSection(
                        permission = null,
                        onOpenSettings = {},
                        onOpenBatteryGuide = {
                            guide = BatteryGuideViewModel(provider, "Google")
                            showGuide = true
                        },
                    )
                }
            }
        }
        assertFalse(runBlocking { provider.observe().first() }.batteryGuideSeen)

        composeRule.onNodeWithTag(BatteryGuideTestTags.SKIP).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(1, finished)
        assertTrue(runBlocking { provider.observe().first() }.batteryGuideSeen)

        // 앱의 PermissionSettingsRoute처럼 section을 스크롤 없는 Column에 바로 그리므로 performScrollTo를 쓰지 않는다.
        composeRule
            .onNodeWithTag(PermissionSettingsTestTags.BATTERY_GUIDE)
            .assertIsDisplayed()
            .performClick()
        composeRule.onNodeWithText(string(R.string.battery_guide_title)).assertIsDisplayed()
        composeRule.onNodeWithTag(BatteryGuideTestTags.OPEN_BATTERY_SETTINGS).performScrollTo().assertIsDisplayed()
    }

    // 설정 화면을 하나도 못 열면 직접 찾으라고 알려 준다.
    @Test
    fun showsHintWhenNoSettingsScreenOpens() {
        setGuide(manufacturer = "Google", opens = false)
        composeRule.onNodeWithTag(BatteryGuideTestTags.SETTINGS_UNAVAILABLE).assertDoesNotExist()

        composeRule.onNodeWithTag(BatteryGuideTestTags.OPEN_BATTERY_SETTINGS).performScrollTo().performClick()
        composeRule.onNodeWithTag(BatteryGuideTestTags.SETTINGS_UNAVAILABLE).performScrollTo().assertIsDisplayed()
    }

    // 연달아 눌러도 다음 단계로는 한 번만 넘긴다. "설정했어요"는 설정을 한 번 연 뒤에 나온다.
    @Test
    fun doubleTapFinishesOnce() {
        setGuide(manufacturer = "Google")
        composeRule.onNodeWithTag(BatteryGuideTestTags.OPEN_BATTERY_SETTINGS).performScrollTo().performClick()

        composeRule
            .onNodeWithTag(BatteryGuideTestTags.DONE)
            .performScrollTo()
            .performClick()
            .performClick()
        composeRule.waitForIdle()
        assertEquals(1, finished)
    }
}
