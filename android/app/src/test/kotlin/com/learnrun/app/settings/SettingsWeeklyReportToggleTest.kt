package com.learnrun.app.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import com.learnrun.app.AppFeatureFlags
import com.learnrun.app.navigation.LearnRunNavHost
import com.learnrun.app.navigation.LearnRunRoutes
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.fixtures.fake.FakePermissionStateProvider
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

// 018 T069: 설정 > 알림에 "주간 리포트 알림" 토글이 012 항목 아래 있고, 바꾸면 프로필 patch 한 번으로 저장한다. 알림 권한이 없으면 안내한다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class SettingsWeeklyReportToggleTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val owner = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00001869"))
    private val clock = FixedClock(Instant.parse("2026-11-02T00:00:00Z"), ZoneId.of("Asia/Seoul"))

    @Test
    fun `주간 리포트 알림은 알림 그룹의 012 항목 바로 아래에 있다`() {
        val notification = visibleSettingsItems(AppFeatureFlags()).filter { it.group == SettingsGroup.NOTIFICATION }

        assertEquals(listOf(SettingsItem.RUN_REMINDER, SettingsItem.NOTIFICATION, SettingsItem.WEEKLY_REPORT), notification)
        assertTrue(SettingsItem.WEEKLY_REPORT.toggle)
    }

    @Test
    fun `토글을 끄면 콜백을 한 번 부르고 권한이 있으면 기본 설명을 보인다`() {
        val changes = mutableListOf<Boolean>()
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                SettingsScreen(
                    featureFlags = AppFeatureFlags(),
                    onItemClick = {},
                    summary = SettingsSummary(weeklyReportOn = true, weeklyReportBlocked = false),
                    onWeeklyReportChange = { changes += it },
                )
            }
        }

        composeRule.onNodeWithText("월요일 아침에 지난주 리포트가 나오면 알려 드려요").performScrollTo()
        composeRule
            .onNodeWithContentDescription("주간 리포트 알림")
            .performScrollTo()
            .assertIsOn()
            .performClick()

        composeRule.runOnIdle { assertEquals(listOf(false), changes) }
    }

    @Test
    fun `알림 권한이 없으면 받을 수 없다고 안내한다`() {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                SettingsScreen(
                    featureFlags = AppFeatureFlags(),
                    onItemClick = {},
                    summary = SettingsSummary(weeklyReportOn = false, weeklyReportBlocked = true),
                )
            }
        }

        composeRule.onNodeWithText("알림 권한이 없어 받을 수 없어요").performScrollTo()
        composeRule.onNodeWithContentDescription("주간 리포트 알림").performScrollTo().assertIsOff()
    }

    @Test
    fun `설정 화면에서 토글을 바꾸면 프로필 patch 한 번으로 저장한다`() {
        val profiles = CountingProfiles(InMemoryProfileRepository(owner, clock, SeededIdGenerator(1869)))
        lateinit var nav: NavHostController
        composeRule.setContent {
            nav = rememberNavController()
            LearnRunTheme {
                LearnRunNavHost(navController = nav, stageAccountId = owner, preRunClock = clock, profiles = profiles)
            }
        }
        composeRule.runOnIdle { nav.navigate(LearnRunRoutes.SETTINGS) }

        composeRule.onNodeWithContentDescription("주간 리포트 알림").performScrollTo().performClick()

        composeRule.waitUntil { profiles.patches.isNotEmpty() }
        composeRule.runOnIdle {
            assertEquals(listOf(ProfilePatch(weeklyReportNotificationReceive = Patch.Set(false))), profiles.patches)
            assertFalse(runBlocking { profiles.observe().first().weeklyReportNotificationReceive })
        }
    }

    @Test
    fun `설정 요약은 프로필 토글과 알림 권한을 따른다`() =
        runBlocking {
            val profiles = InMemoryProfileRepository(owner, clock, SeededIdGenerator(1870))
            val permissions = FakePermissionStateProvider(clock)
            val summary = flowOf(SettingsSummary()).withWeeklyReport(profiles.observe(), permissions.observe())

            val denied = summary.first { it.weeklyReportOn != null && it.weeklyReportBlocked != null }
            assertEquals(true, denied.weeklyReportOn)
            assertEquals(true, denied.weeklyReportBlocked)

            profiles.patch(ProfilePatch(weeklyReportNotificationReceive = Patch.Set(false)))
            permissions.updateOs { it.copy(notification = GrantState.GRANTED) }
            permissions.refresh()
            val granted = summary.first { it.weeklyReportOn == false && it.weeklyReportBlocked == false }
            assertEquals(false, granted.weeklyReportOn)
        }

    private class CountingProfiles(
        private val inner: InMemoryProfileRepository,
    ) : ProfileRepository by inner {
        val patches = mutableListOf<ProfilePatch>()

        override suspend fun patch(patch: ProfilePatch): DomainResult<UserProfile> {
            patches += patch
            return inner.patch(patch)
        }
    }
}
