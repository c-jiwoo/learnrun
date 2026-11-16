package com.learnrun.feature.onboarding

import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.navigation
import androidx.navigation.compose.rememberNavController
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.onboarding.FakeOnboardingRepository
import com.learnrun.core.fixtures.onboarding.OnboardingFixtures
import com.learnrun.feature.onboarding.reminder.ReminderRoute
import com.learnrun.feature.onboarding.reminder.ReminderStepViewModel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId

/** 019 FR-010: 온보딩 단계의 뒤로가기는 앞 단계로 가고, 012 알림 화면을 넣은 알림 단계에도 뒤로 키가 있다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OnboardingBackTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var nav: NavHostController

    private fun setSteps() {
        compose.setContent {
            nav = rememberNavController()
            NavHost(navController = nav, startDestination = "start") {
                composable("start") { Text("start") }
                navigation(startDestination = OnboardingRoutes.RESUME, route = OnboardingRoutes.GRAPH) {
                    composable(OnboardingRoutes.RESUME) { Text("resume") }
                    OnboardingRoutes.STEPS.forEach { step -> composable(OnboardingRoutes.step(step)) { Text(step.name) } }
                }
            }
        }
    }

    @Test
    fun `앞 단계가 쌓여 있으면 그 단계로 돌아간다`() {
        setSteps()
        compose.runOnIdle {
            nav.navigate(OnboardingRoutes.step(OnboardingStep.GOAL))
            nav.navigate(OnboardingRoutes.step(OnboardingStep.WEEKLY_FREQUENCY))
        }

        compose.runOnIdle { nav.backFromStep(OnboardingStep.WEEKLY_FREQUENCY) }

        compose.runOnIdle { assertEquals(OnboardingRoutes.step(OnboardingStep.GOAL), nav.currentDestination?.route) }
    }

    @Test
    fun `이어 하기로 바로 들어온 단계는 앞 단계 화면을 새로 연다`() {
        setSteps()
        compose.runOnIdle {
            nav.navigate(OnboardingRoutes.GRAPH)
            nav.navigate(OnboardingRoutes.step(OnboardingStep.REMINDER)) { popUpTo(OnboardingRoutes.RESUME) { inclusive = true } }
        }

        compose.runOnIdle { nav.backFromStep(OnboardingStep.REMINDER) }

        compose.runOnIdle {
            assertEquals(OnboardingRoutes.step(OnboardingStep.WEEKLY_FREQUENCY), nav.currentDestination?.route)
            // 알림 단계는 지워서 다시 뒤로 가도 알림 단계로 돌아오지 않는다.
            assertEquals("start", nav.previousBackStackEntry?.destination?.route)
        }
    }

    @Test
    fun `알림 단계는 012 화면을 질문과 같은 틀에 넣어 진행 막대와 뒤로 키를 그린다`() {
        val clock = FixedClock(OnboardingFixtures.STARTED_AT, ZoneId.of("Asia/Seoul"))
        val profiles = InMemoryProfileRepository(OnboardingFixtures.USER_ID, clock, SeededIdGenerator(1))
        val viewModel = ReminderStepViewModel(FakeOnboardingRepository(profiles))
        var backs = 0
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                ReminderRoute(
                    viewModel,
                    reminderContent = { _, _, frame -> frame(Modifier, { Text("다음") }, {}) { Text("012") } },
                    onCompleted = {},
                    onBack = { backs++ },
                )
            }
        }

        // 질문 1~4처럼 마지막 단계도 "질문 5 / 5"를 보인다(S15P31E104-627).
        compose.onNodeWithText("질문 5 / 5").assertExists()
        compose.onNodeWithText("012").assertExists()
        compose.onNodeWithTag(OnboardingTestTags.BACK).performClick()

        assertEquals(1, backs)
    }
}
