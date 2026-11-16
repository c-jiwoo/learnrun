package com.learnrun.app.navigation

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import com.learnrun.app.settings.SettingsTestTags
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.records.navigation.RecordsDestinations
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 하단 탭 두 개를 두 손가락으로 같이 누르면 두 탭 화면이 겹쳐 보이거나 전환 중에 멈췄다(S15P31E104-644).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class TabMultiTouchNavigationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var nav: NavHostController

    private fun setShell() {
        composeRule.setContent {
            nav = rememberNavController()
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(hasValidMeasurement = false, navController = nav)
            }
        }
        composeRule.onNodeWithTag(NavigationTestTags.STAGE_LOCKED).assertIsDisplayed()
    }

    private fun tabCenter(tab: TopLevelDestination): Offset {
        val island = composeRule.onNodeWithTag(NavigationTestTags.NAV_ISLAND).fetchSemanticsNode().boundsInRoot
        val item = composeRule.onNodeWithTag(NavigationTestTags.tab(tab)).fetchSemanticsNode().boundsInRoot
        return item.center - island.topLeft
    }

    // 두 손가락을 같이 대고 [first] 손가락을 먼저, [second] 손가락을 바로 뒤에 같은 프레임 안에서 뗀다.
    private fun twoFingerTap(
        first: TopLevelDestination,
        second: TopLevelDestination,
    ) {
        val a = tabCenter(first)
        val b = tabCenter(second)
        composeRule.onNodeWithTag(NavigationTestTags.NAV_ISLAND).performTouchInput {
            down(0, a)
            down(1, b)
            up(0)
            up(1)
        }
    }

    private fun shownTabRoots(): List<String> =
        buildList {
            if (exists(NavigationTestTags.STAGE_LOCKED)) add("홈")
            if (exists(NavigationTestTags.RECORDS_HOME)) add("기록")
            if (exists(SettingsTestTags.GROUP_HEADER)) add("설정")
        }

    private fun exists(tag: String) = composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    // 하단 탭 전환은 바로 바꾸는 전환이라 두 화면이 같이 있는 프레임이 잠깐([INSTANT_OVERLAP_FRAMES]) 뿐이다.
    // crossfade로 되돌아가거나 전환 중에 멈추면 그보다 오래 겹친다.
    private var overlapRun = 0

    private fun advanceFrameAndCheck() {
        composeRule.mainClock.advanceTimeByFrame()
        val shown = shownTabRoots()
        overlapRun = if (shown.size > 1) overlapRun + 1 else 0
        assertFalse("탭 화면이 ${overlapRun}프레임째 겹쳐 보인다: $shown", overlapRun > INSTANT_OVERLAP_FRAMES)
    }

    private fun assertNeverOverlaps() {
        composeRule.mainClock.autoAdvance = false
        repeat(OVERLAP_FRAMES) { advanceFrameAndCheck() }
        assertEquals(0, overlapRun)
        composeRule.mainClock.autoAdvance = true
    }

    @Test
    fun `홈과 기록을 두 손가락으로 같이 누르면 먼저 뗀 탭 하나로만 간다`() {
        setShell()
        composeRule.mainClock.autoAdvance = false

        twoFingerTap(TopLevelDestination.RECORDS, TopLevelDestination.STAGE)
        assertNeverOverlaps()

        composeRule.waitForIdle()
        composeRule.runOnIdle { assertEquals(RecordsDestinations.LIST, nav.currentDestination?.route) }
        composeRule.onNodeWithTag(NavigationTestTags.RECORDS_HOME).assertIsDisplayed()
        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.RECORDS)).assertIsSelected()
        assertEquals(listOf("기록"), shownTabRoots())
    }

    @Test
    fun `기록과 설정을 두 손가락으로 같이 누르면 먼저 뗀 탭 하나로만 간다`() {
        setShell()
        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.RECORDS)).performClick()
        composeRule.onNodeWithTag(NavigationTestTags.RECORDS_HOME).assertIsDisplayed()
        composeRule.mainClock.autoAdvance = false

        twoFingerTap(TopLevelDestination.SETTINGS, TopLevelDestination.RECORDS)
        assertNeverOverlaps()

        composeRule.waitForIdle()
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.SETTINGS, nav.currentDestination?.route) }
        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.SETTINGS)).assertIsSelected()
        assertEquals(listOf("설정"), shownTabRoots())
    }

    @Test
    fun `두 손가락 연타를 되풀이해도 탭 화면이 겹치지 않고 마지막에 간 탭 하나만 남는다`() {
        setShell()
        composeRule.mainClock.autoAdvance = false
        repeat(REPEAT_TAPS) { i ->
            if (i % 2 == 0) {
                twoFingerTap(TopLevelDestination.RECORDS, TopLevelDestination.STAGE)
            } else {
                twoFingerTap(TopLevelDestination.STAGE, TopLevelDestination.RECORDS)
            }
            // 사람이 연타하는 간격(두세 프레임)만 두고 다시 누른다.
            repeat(2) { advanceFrameAndCheck() }
        }
        assertNeverOverlaps()
        composeRule.waitForIdle()

        val route = composeRule.runOnIdle { nav.currentDestination?.route }
        val expected = if (route == LearnRunRoutes.STAGE) "홈" else "기록"
        assertEquals(listOf(expected), shownTabRoots())
    }

    private companion object {
        const val OVERLAP_FRAMES = 40
        const val INSTANT_OVERLAP_FRAMES = 3
        const val REPEAT_TAPS = 8
    }
}
