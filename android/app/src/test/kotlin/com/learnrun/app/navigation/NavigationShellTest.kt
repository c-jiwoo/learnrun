package com.learnrun.app.navigation

import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.learnrun.app.AppFeatureFlags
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

// Robolectric 4.17은 SDK 37을 아직 지원하지 않아 지원하는 최신 SDK 36으로 돌린다.
// HiltAndroidApp 없이 화면만 그리려고 기본 Application을 쓴다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class NavigationShellTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun string(
        @StringRes id: Int,
    ) = composeRule.activity.getString(id)

    private fun setShell(
        hasValidMeasurement: Boolean = false,
        flags: AppFeatureFlags = AppFeatureFlags(),
    ) {
        val reader = if (hasValidMeasurement) FakeTodayRunPlanReader(readyStagePlan()) else null
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(
                    hasValidMeasurement = hasValidMeasurement,
                    featureFlags = flags,
                    todayRunPlanReader = reader,
                )
            }
        }
    }

    private fun tabLabels(): List<String> = textsOf(NavigationTestTags.BOTTOM_TAB)

    private fun settingsGroupTitles(): List<String> = textsOf(SettingsTestTags.GROUP_HEADER)

    private fun textsOf(tag: String): List<String> =
        composeRule
            .onAllNodesWithTag(tag, useUnmergedTree = true)
            .fetchSemanticsNodes()
            .map { node ->
                node.config
                    .getOrNull(SemanticsProperties.Text)
                    .orEmpty()
                    .joinToString("")
            }

    @Test
    fun `MVP1 하단 탭은 홈·기록·설정 세 개다`() {
        setShell()

        assertEquals(
            listOf(string(R.string.tab_stage), string(R.string.tab_records), string(R.string.tab_settings)),
            tabLabels(),
        )
    }

    @Test
    fun `MVP2 플래그를 켜면 친구 탭이 네 번째로 붙는다`() {
        setShell(flags = AppFeatureFlags(friendsEnabled = true))

        assertEquals(
            listOf(
                string(R.string.tab_stage),
                string(R.string.tab_records),
                string(R.string.tab_settings),
                string(R.string.tab_friends),
            ),
            tabLabels(),
        )
    }

    @Test
    fun `첫 유효 측정 전에는 잠긴 스테이지 화면이 홈이다`() {
        setShell(hasValidMeasurement = false)

        composeRule.onNodeWithTag(NavigationTestTags.STAGE_LOCKED).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.stage_locked_title)).assertIsDisplayed()
        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.STAGE)).assertIsSelected()
    }

    @Test
    fun `유효 측정이 있으면 잠기지 않은 스테이지 화면이 홈이다`() {
        setShell(hasValidMeasurement = true)

        composeRule.onNodeWithTag(NavigationTestTags.STAGE_HOME).assertIsDisplayed()
        composeRule.onNodeWithText("현재 5단계").assertIsDisplayed()
        // 이번 주 몇 번째 회차인지는 섬을 눌러 연 단계 시트에서 본다.
        composeRule.onNodeWithTag("stage_node_current").performClick()
        composeRule.onNodeWithText("이번 주 1번째").assertIsDisplayed()
        composeRule.onNodeWithTag(NavigationTestTags.STAGE_LOCKED).assertDoesNotExist()
    }

    @Test
    fun `나의 기록 탭을 누르면 나의 기록 화면으로 간다`() {
        setShell()

        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.RECORDS)).performClick()

        composeRule.onNodeWithTag(NavigationTestTags.RECORDS_HOME).assertIsDisplayed()
        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.RECORDS)).assertIsSelected()
    }

    @Test
    fun `설정 그룹은 계정·목표와 달리기·알림·연결·권한과 기록 안정성·개인정보와 동의 순서다`() {
        setShell()

        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.SETTINGS)).performClick()

        assertEquals(
            listOf(
                string(R.string.settings_group_account),
                string(R.string.settings_group_goal_running),
                string(R.string.settings_group_notification),
                string(R.string.settings_group_connection),
                string(R.string.settings_group_permission_reliability),
                string(R.string.settings_group_privacy_consent),
            ),
            settingsGroupTitles(),
        )
    }

    @Test
    fun `MVP2 플래그를 켜면 친구 설정 그룹이 마지막에 붙는다`() {
        setShell(flags = AppFeatureFlags(friendsEnabled = true))

        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.SETTINGS)).performClick()

        assertEquals(string(R.string.settings_group_friends), settingsGroupTitles().last())
        assertEquals(7, settingsGroupTitles().size)
    }

    @Test
    fun `설정 항목을 누르면 app 모듈 route로 해당 자리로 이동한다`() {
        setShell()

        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.SETTINGS)).performClick()
        composeRule
            .onNodeWithTag(SettingsTestTags.item(SettingsItem.CONSENT))
            .performScrollTo()
            .performClick()

        composeRule.onNodeWithTag(NavigationTestTags.PLACEHOLDER).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.settings_item_consent)).assertIsDisplayed()
    }
}
