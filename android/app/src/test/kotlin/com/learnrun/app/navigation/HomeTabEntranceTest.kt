package com.learnrun.app.navigation

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import com.learnrun.core.designsystem.component.StaggeredEntrance
import com.learnrun.core.designsystem.component.rememberStaggeredEntrance
import com.learnrun.core.designsystem.component.staggeredEnter
import com.learnrun.core.designsystem.theme.LearnRunMotion
import com.learnrun.core.designsystem.theme.LearnRunTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 홈은 탭을 오가도 back stack의 같은 화면 기록이 남아, 저장된 '이미 재생함' 때문에 등장 애니메이션이 처음 한 번만 돌았다(S15P31E104-644).
// 홈 화면 안의 등장 시계(위 줄 slot에서 같은 rememberStaggeredEntrance를 쓴다)가 탭으로 다시 열 때 0부터 다시 도는지 본다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class HomeTabEntranceTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val motion = LearnRunMotion()
    private lateinit var nav: NavHostController
    private var entrance: StaggeredEntrance? = null

    private fun setHome() {
        val reader = FakeTodayRunPlanReader(readyStagePlan())
        composeRule.setContent {
            nav = rememberNavController()
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(
                    hasValidMeasurement = true,
                    todayRunPlanReader = reader,
                    navController = nav,
                    homeTopBar = {
                        val clock = rememberStaggeredEntrance()
                        entrance = clock
                        Text("홈 위 줄", Modifier.staggeredEnter(clock, 0))
                    },
                )
            }
        }
        composeRule.onNodeWithTag(NavigationTestTags.STAGE_HOME).assertIsDisplayed()
    }

    private fun progress(): Float = composeRule.runOnIdle { requireNotNull(entrance).progress }

    private fun playThrough() = composeRule.mainClock.advanceTimeBy((motion.enter.durationMillis + PLAY_MARGIN_MILLIS).toLong())

    @Test
    fun `다른 탭에 다녀와 홈 탭을 다시 열면 등장 애니메이션이 처음부터 다시 돈다`() {
        setHome()
        assertEquals(1f, progress())

        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.RECORDS)).performClick()
        composeRule.onNodeWithTag(NavigationTestTags.RECORDS_HOME).assertIsDisplayed()

        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.STAGE)).performClick()
        repeat(2) { composeRule.mainClock.advanceTimeByFrame() }
        assertEquals(0f, progress())

        composeRule.mainClock.advanceTimeBy(motion.enter.durationMillis / 2L)
        val middle = progress()
        assertTrue("반쯤 올라와야 한다: $middle", middle > 0f && middle < 1f)

        playThrough()
        assertEquals(1f, progress())
    }

    @Test
    fun `설정 탭에 다녀와도 홈 탭 등장 애니메이션이 다시 돈다`() {
        setHome()
        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.SETTINGS)).performClick()
        composeRule.waitForIdle()

        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.STAGE)).performClick()
        repeat(2) { composeRule.mainClock.advanceTimeByFrame() }
        assertEquals(0f, progress())
        playThrough()
        assertEquals(1f, progress())
    }

    @Test
    fun `홈에서 연 하위 화면에서 뒤로 돌아오면 끝난 모습이다`() {
        setHome()
        composeRule.runOnIdle { nav.navigate(LearnRunRoutes.nextGoal()) }
        composeRule.waitForIdle()
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.NEXT_GOAL, nav.currentDestination?.route) }

        composeRule.mainClock.autoAdvance = false
        composeRule.runOnIdle { nav.popBackStack() }
        repeat(2) { composeRule.mainClock.advanceTimeByFrame() }
        assertEquals(1f, progress())
    }

    private companion object {
        const val PLAY_MARGIN_MILLIS = 300
    }
}
