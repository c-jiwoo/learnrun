package com.learnrun.app.navigation

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import com.learnrun.app.settings.SettingsItem
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.assessment.AssessmentRoutes
import com.learnrun.feature.records.navigation.RecordsDestinations
import com.learnrun.feature.records.navigation.recordsGraph
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.YearMonth

// 몇 프레임만 흘린다. 기본 crossfade(700ms)는 아직 끝나지 않는다.
private const val FRAMES_MILLIS = 100L

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class RecordsNavigationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var navController: NavHostController

    private fun setShell() {
        composeRule.setContent {
            navController = rememberNavController()
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(navController = navController)
            }
        }
    }

    private fun openRecordsTab() {
        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.RECORDS)).performClick()
        composeRule.waitForIdle()
    }

    private fun navigate(route: String) {
        composeRule.runOnIdle { navController.navigate(route) }
        composeRule.waitForIdle()
    }

    private fun back() {
        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()
    }

    private fun assertRoute(route: String) {
        composeRule.runOnIdle { assertEquals(route, navController.currentDestination?.route) }
    }

    private fun assertRecordsSelected() {
        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.RECORDS)).assertIsSelected()
    }

    @Test
    fun `records tab opens list and repeated taps do not add list entries`() {
        setShell()
        openRecordsTab()
        assertRoute(RecordsDestinations.LIST)
        composeRule.onNodeWithTag(NavigationTestTags.RECORDS_HOME).assertIsDisplayed()
        assertRecordsSelected()

        openRecordsTab()
        back()

        assertRoute(LearnRunRoutes.STAGE)
        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.STAGE)).assertIsSelected()
    }

    @Test
    fun `legacy records entry opens list without reassessment action`() {
        setShell()

        navigate(LearnRunRoutes.RECORDS)

        assertRoute(RecordsDestinations.LIST)
        assertRecordsSelected()
        composeRule.onNodeWithText("실력 측정").assertDoesNotExist()
    }

    @Test
    fun `all nested records destinations keep records selected and back returns to list`() {
        setShell()
        openRecordsTab()

        listOf(
            RecordsDestinations.detail("run-123") to RecordsDestinations.DETAIL,
            RecordsDestinations.GROWTH to RecordsDestinations.GROWTH,
            RecordsDestinations.album(YearMonth.of(2026, 10)) to RecordsDestinations.ALBUM,
            RecordsDestinations.WEIGHT to RecordsDestinations.WEIGHT,
        ).forEach { (route, pattern) ->
            navigate(route)

            assertRoute(pattern)
            assertRecordsSelected()
            composeRule.onNodeWithTag(NavigationTestTags.PLACEHOLDER).assertIsDisplayed()

            back()
            assertRoute(RecordsDestinations.LIST)
        }
    }

    // S15P31E104-619: 다른 탭에 다녀오면 저장한 하위 화면을 되살리지 않고 기록 탭 첫 화면을 새로 연다.
    @Test
    fun `switching tabs opens records list instead of restoring detail`() {
        setShell()
        openRecordsTab()
        navigate(RecordsDestinations.detail("run-123"))

        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.SETTINGS)).performClick()
        assertRoute(LearnRunRoutes.SETTINGS)
        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.SETTINGS)).assertIsSelected()
        openRecordsTab()

        assertRoute(RecordsDestinations.LIST)
        composeRule.onNodeWithTag(NavigationTestTags.RECORDS_HOME).assertIsDisplayed()
        assertRecordsSelected()
        back()
        assertRoute(LearnRunRoutes.STAGE)
    }

    @Test
    fun `switching through stage opens records list instead of restoring album`() {
        setShell()
        openRecordsTab()
        navigate(RecordsDestinations.album(YearMonth.of(2025, 12)))

        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.STAGE)).performClick()
        assertRoute(LearnRunRoutes.STAGE)
        openRecordsTab()

        assertRoute(RecordsDestinations.LIST)
        assertRecordsSelected()
    }

    @Test
    fun `switching tabs opens a new records list entry`() {
        setShell()
        openRecordsTab()
        val listEntryId = composeRule.runOnIdle { navController.currentBackStackEntry?.id }

        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.SETTINGS)).performClick()
        composeRule.waitForIdle()
        openRecordsTab()

        // 새 entry라 목록 스크롤도 맨 위에서 시작한다.
        assertRoute(RecordsDestinations.LIST)
        composeRule.runOnIdle { assertNotEquals(listEntryId, navController.currentBackStackEntry?.id) }
    }

    @Test
    fun `reselecting records tab from detail pops back to list`() {
        setShell()
        openRecordsTab()
        navigate(RecordsDestinations.detail("run-123"))

        openRecordsTab()

        assertRoute(RecordsDestinations.LIST)
        assertRecordsSelected()
        composeRule.onNodeWithTag(NavigationTestTags.RECORDS_HOME).assertIsDisplayed()
        back()
        assertRoute(LearnRunRoutes.STAGE)
    }

    @Test
    fun `reselecting records tab at list keeps the same entry`() {
        setShell()
        openRecordsTab()
        val listEntryId = composeRule.runOnIdle { navController.currentBackStackEntry?.id }

        repeat(3) { openRecordsTab() }

        assertRoute(RecordsDestinations.LIST)
        composeRule.runOnIdle { assertEquals(listEntryId, navController.currentBackStackEntry?.id) }
    }

    @Test
    fun `settings sub screen hides tabs and back returns to settings`() {
        setShell()
        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.SETTINGS)).performClick()
        navigate(LearnRunRoutes.settingsItem(SettingsItem.GOAL))

        // 설정 하위 화면에서는 하단 탭을 숨기므로 뒤로 가기로 설정 목록에 돌아간다.
        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.SETTINGS)).assertDoesNotExist()
        back()
        assertRoute(LearnRunRoutes.SETTINGS)
        back()
        assertRoute(LearnRunRoutes.STAGE)
    }

    // S15P31E104-583: 메뉴 없는 화면의 하단 버튼을 연달아 누르면 두 번째 탭이 새로 생긴 메뉴의 '기록'에 떨어졌다.
    // 기록 탭에 저장된 성장세가 되살아나 홈 대신 성장세로 갔다(QA 4차 F55). 메뉴가 다 들어오기 전 탭은 받지 않는다.
    @Test
    fun `menu appearing after a full screen ignores taps until it settles`() {
        setShell()
        openRecordsTab()
        navigate(RecordsDestinations.GROWTH)
        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.SETTINGS)).performClick()
        navigate(LearnRunRoutes.settingsItem(SettingsItem.GOAL))
        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.RECORDS)).assertDoesNotExist()

        composeRule.mainClock.autoAdvance = false
        // 측정 수준 안내의 '확인'(AssessmentNavigation.onFinished)과 같은 이동이다.
        composeRule.runOnIdle {
            navController.navigate(LearnRunRoutes.STAGE) {
                popUpTo(navController.graph.findStartDestination().id)
                launchSingleTop = true
            }
        }
        composeRule.mainClock.advanceTimeBy(FRAMES_MILLIS)
        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.RECORDS)).performClick()
        composeRule.mainClock.advanceTimeBy(FRAMES_MILLIS)
        assertRoute(LearnRunRoutes.STAGE)

        // 메뉴가 다 들어온 뒤에는 평소처럼 기록 탭 첫 화면을 연다(S15P31E104-619).
        composeRule.mainClock.autoAdvance = true
        openRecordsTab()
        assertRoute(RecordsDestinations.LIST)
        assertRecordsSelected()
    }

    @Test
    fun `reselecting records tab from detail opened over stage opens list`() {
        setShell()
        navigate(RecordsDestinations.detail("run-123"))
        assertRecordsSelected()

        openRecordsTab()

        assertRoute(RecordsDestinations.LIST)
        back()
        assertRoute(LearnRunRoutes.STAGE)
    }

    @Test
    fun `records list stays list after reselect and switching tabs`() {
        setShell()
        openRecordsTab()
        navigate(RecordsDestinations.detail("run-123"))
        openRecordsTab()

        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.SETTINGS)).performClick()
        composeRule.waitForIdle()
        assertRoute(LearnRunRoutes.SETTINGS)
        openRecordsTab()

        assertRoute(RecordsDestinations.LIST)
        back()
        assertRoute(LearnRunRoutes.STAGE)
    }

    @Test
    fun `tab root switch is instant but back keeps crossfade`() {
        setShell()
        composeRule.mainClock.autoAdvance = false

        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.RECORDS)).performClick()
        composeRule.mainClock.advanceTimeBy(FRAMES_MILLIS)
        composeRule.onNodeWithTag(NavigationTestTags.RECORDS_HOME).assertExists()
        composeRule.onNodeWithTag(NavigationTestTags.STAGE_LOCKED).assertDoesNotExist()

        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeRule.mainClock.advanceTimeBy(FRAMES_MILLIS)
        // 뒤로 가기는 기본 crossfade(700ms) 중이라 두 화면이 함께 있다.
        composeRule.onNodeWithTag(NavigationTestTags.STAGE_LOCKED).assertExists()
        composeRule.onNodeWithTag(NavigationTestTags.RECORDS_HOME).assertExists()

        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.onNodeWithTag(NavigationTestTags.RECORDS_HOME).assertDoesNotExist()
        // 홈 탭으로 돌아가는 것도 탭 선택이면 바로 바뀐다.
        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.RECORDS)).performClick()
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.STAGE)).performClick()
        composeRule.mainClock.advanceTimeBy(FRAMES_MILLIS)
        composeRule.onNodeWithTag(NavigationTestTags.STAGE_LOCKED).assertExists()
        composeRule.onNodeWithTag(NavigationTestTags.RECORDS_HOME).assertDoesNotExist()
    }

    @Test
    fun `reselecting stage tab at home keeps the same entry`() {
        setShell()
        val stageEntryId = composeRule.runOnIdle { navController.currentBackStackEntry?.id }

        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.STAGE)).performClick()
        composeRule.waitForIdle()

        assertRoute(LearnRunRoutes.STAGE)
        composeRule.runOnIdle { assertEquals(stageEntryId, navController.currentBackStackEntry?.id) }
    }

    @Test
    fun `records reassessment opens assessment start and back returns directly to list`() {
        setShell()
        openRecordsTab()

        navigate(AssessmentRoutes.REASSESS)
        composeRule.waitForIdle()

        assertRoute(LearnRunRoutes.REASSESSMENT_START)
        composeRule.onNodeWithTag("run_start_assessment_reassessment").assertIsDisplayed()
        back()
        assertRoute(RecordsDestinations.LIST)
        assertRecordsSelected()
    }

    @Test
    fun `graph delivers decoded run id and month to screen callbacks`() {
        composeRule.setContent {
            navController = rememberNavController()
            LearnRunTheme(darkTheme = false) {
                NavHost(navController, startDestination = RecordsDestinations.ROOT) {
                    recordsGraph(
                        listScreen = { Text("list callback") },
                        detailScreen = { Text("run callback: $it") },
                        growthScreen = { Text("growth callback") },
                        albumScreen = { Text("month callback: $it") },
                        weightScreen = { Text("weight callback") },
                    )
                }
            }
        }
        composeRule.onNodeWithText("list callback").assertIsDisplayed()

        val runId = "run/with space?#%한글"
        navigate(RecordsDestinations.detail(runId))
        composeRule.onNodeWithText("run callback: $runId").assertIsDisplayed()

        navigate(RecordsDestinations.album(YearMonth.of(2026, 1)))
        composeRule.onNodeWithText("month callback: 2026-01").assertIsDisplayed()

        navigate(RecordsDestinations.GROWTH)
        composeRule.onNodeWithText("growth callback").assertIsDisplayed()

        navigate(RecordsDestinations.WEIGHT)
        composeRule.onNodeWithText("weight callback").assertIsDisplayed()
    }
}
