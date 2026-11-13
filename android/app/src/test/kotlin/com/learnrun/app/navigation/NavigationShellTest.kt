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
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import com.learnrun.app.AppFeatureFlags
import com.learnrun.app.R
import com.learnrun.app.settings.PrivacyPolicyTestTags
import com.learnrun.app.settings.SettingsItem
import com.learnrun.app.settings.SettingsTestTags
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
    fun `MVP2 플래그를 켜면 친구 탭이 설정 앞에 붙는다`() {
        setShell(flags = AppFeatureFlags(friendsEnabled = true))

        assertEquals(
            listOf(
                string(R.string.tab_stage),
                string(R.string.tab_records),
                string(R.string.tab_friends),
                string(R.string.tab_settings),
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
        composeRule.onNodeWithText("현재 스테이지 5").assertIsDisplayed()
        // 섬을 누르면 그 스테이지 시트가 열린다.
        composeRule.onNodeWithTag("stage_node_current").performClick()
        composeRule.onNodeWithTag("stage_start_run").assertExists()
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
    fun `설정 항목을 누르면 app 모듈 route로 해당 자리로 이동한다`() {
        setShell()

        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.SETTINGS)).performClick()
        composeRule.scrollAboveNavIsland(SettingsTestTags.item(SettingsItem.CONSENT)).performClick()

        composeRule.onNodeWithTag(NavigationTestTags.PLACEHOLDER).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.settings_item_consent)).assertIsDisplayed()
    }

    private fun bounds(
        tag: String,
        useUnmergedTree: Boolean = false,
    ) = composeRule.onNodeWithTag(tag, useUnmergedTree).fetchSemanticsNode().boundsInRoot

    private fun islandTop() = bounds(NavigationTestTags.NAV_ISLAND).top

    @Test
    fun `홈 디오라마는 하단 메뉴 아일랜드 아래까지 그린다`() {
        setShell(hasValidMeasurement = true)

        assertTrue(bounds(NavigationTestTags.STAGE_HOME).bottom > islandTop())
    }

    @Test
    fun `잠긴 홈의 측정 시작 버튼은 하단 메뉴 아일랜드에 가리지 않는다`() {
        setShell(hasValidMeasurement = false)

        assertTrue(bounds(NavigationTestTags.STAGE_LOCKED).bottom <= islandTop())
    }

    @Test
    fun `설정을 끝까지 내리면 마지막 줄이 하단 메뉴 아일랜드 위에 온다`() {
        setShell()

        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.SETTINGS)).performClick()
        // 스크롤 끝까지 내려 마지막 줄 아래 여백까지 보이게 한다.
        repeat(5) { composeRule.onRoot().performTouchInput { swipeUp() } }
        composeRule.waitForIdle()

        assertTrue(bounds(SettingsTestTags.VERSION).bottom <= islandTop())
    }

    @Test
    fun `설정 하위 화면에서는 하단 탭을 숨기고 설정 목록으로 돌아오면 다시 보여 준다`() {
        setShell()

        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.SETTINGS)).performClick()
        composeRule.scrollAboveNavIsland(SettingsTestTags.item(SettingsItem.CONSENT)).performClick()

        assertEquals(emptyList<String>(), tabLabels())

        composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }

        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.SETTINGS)).assertIsSelected()
    }

    @Test
    fun `자리 표시 화면의 뒤로 키는 이전 화면으로 돌아간다`() {
        setShell()

        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.SETTINGS)).performClick()
        composeRule.scrollAboveNavIsland(SettingsTestTags.item(SettingsItem.CONSENT)).performClick()
        composeRule.onNodeWithTag(NavigationTestTags.PLACEHOLDER_BACK).performClick()

        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.SETTINGS)).assertIsSelected()
    }

    // 019 FR-012: 개인정보 처리방침은 앱 안 화면에서 본문을 보여 주고, 뒤로 키·시스템 뒤로가기 모두 설정으로 돌아간다.
    @Test
    fun `개인정보 처리방침은 뒤로 키가 있는 화면에서 본문을 보여 준다`() {
        setShell()

        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.SETTINGS)).performClick()
        composeRule.scrollAboveNavIsland(SettingsTestTags.item(SettingsItem.PRIVACY_POLICY)).performClick()
        composeRule.onNodeWithTag(PrivacyPolicyTestTags.SCREEN).assertIsDisplayed()
        composeRule.onNodeWithText("시행일", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag(PrivacyPolicyTestTags.BACK).performClick()

        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.SETTINGS)).assertIsSelected()

        composeRule.scrollAboveNavIsland(SettingsTestTags.item(SettingsItem.PRIVACY_POLICY)).performClick()
        composeRule.onNodeWithTag(PrivacyPolicyTestTags.SCREEN).assertIsDisplayed()
        composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }

        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.SETTINGS)).assertIsSelected()
    }
}
