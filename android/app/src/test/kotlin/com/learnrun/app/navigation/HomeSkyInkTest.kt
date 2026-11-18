package com.learnrun.app.navigation

import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.navigation.compose.rememberNavController
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.designsystem.theme.LocalSkyContentColor
import com.learnrun.feature.engagement.home.HomeEngagementBar
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// S15P31E104-673: 1단계 사용자가 홈 섬을 우주(28~30단계)까지 끌어 봐도 012 위 줄(XP·연속)이 진한 글자로 남아 하늘에 묻혔다.
// 004 홈의 기본 위 줄만 하늘 지형 글자색을 따랐고, 앱이 실제로 넣는 012 위 줄(topBarContent)에는 색이 전해지지 않았다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class HomeSkyInkTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var ink: Color = Color.Unspecified

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `1단계에서 우주 단계까지 끌어 보면 위 줄 slot이 우주 하늘 글자색을 받는다`() {
        val reader = FakeTodayRunPlanReader(readyStagePlan(completedRuns = 2, current = 1))
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(
                    hasValidMeasurement = true,
                    todayRunPlanReader = reader,
                    navController = rememberNavController(),
                    homeTopBar = {
                        ink = LocalSkyContentColor.current
                        HomeEngagementBar(totalXp = 20, currentStreak = 0)
                    },
                )
            }
        }
        composeRule.onNodeWithTag(NavigationTestTags.STAGE_HOME).assertIsDisplayed()
        // 1단계는 도시 하늘: 진한 글자.
        assertEquals(CITY_ON_SKY, composeRule.runOnIdle { ink })

        val islands = composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions))
        repeat(SPACE_STAGE - 1) {
            islands.performCustomAccessibilityActionWithLabel(BROWSE_NEXT)
            composeRule.mainClock.advanceTimeBy(SETTLE_MILLIS)
            composeRule.waitForIdle()
        }
        // 우주 하늘: 흰 글자.
        assertEquals(Color.White, composeRule.runOnIdle { ink })
    }

    private companion object {
        const val SPACE_STAGE = 29
        const val SETTLE_MILLIS = 1_500L
        const val BROWSE_NEXT = "다음 스테이지 보기"
        val CITY_ON_SKY = Color(0xFF141A2E)
    }
}
