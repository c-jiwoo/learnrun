package com.learnrun.app.navigation

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.prerun.PreRunPlans
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId

// 005 측정 모드 시작 화면의 "뒤로".
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class AssessmentStartBackNavigationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var nav: NavHostController
    private val ids = SeededIdGenerator(5025)
    private val clock = FixedClock(Instant.parse("2026-10-22T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val bundle = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 1, clock, ids.newId())

    private fun show(onlyEntry: Boolean) {
        val reader = FakeTodayRunPlanReader(PreRunPlans.ready(bundle))
        composeRule.setContent {
            nav = rememberNavController()
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(navController = nav, todayRunPlanReader = reader)
            }
        }
        composeRule.runOnUiThread {
            nav.navigate(LearnRunRoutes.FIRST_ASSESSMENT_START) {
                if (onlyEntry) popUpTo(nav.graph.id) { inclusive = true }
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun `홈에서 들어온 측정 모드 화면은 뒤로 누르면 홈으로 간다`() {
        show(onlyEntry = false)
        composeRule.onNodeWithContentDescription("뒤로").performClick()
        composeRule.waitForIdle()
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.STAGE, nav.currentDestination?.route) }
    }

    @Test
    fun `첫 실행 흐름으로 들어와 뒤에 화면이 없어도 뒤로 누르면 홈으로 간다`() {
        show(onlyEntry = true)
        composeRule.onNodeWithContentDescription("뒤로").performClick()
        composeRule.waitForIdle()
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.STAGE, nav.currentDestination?.route) }
    }
}
