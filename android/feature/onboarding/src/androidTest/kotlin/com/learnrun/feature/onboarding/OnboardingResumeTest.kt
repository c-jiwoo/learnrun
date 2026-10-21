package com.learnrun.feature.onboarding

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.core.domain.onboarding.OnboardingStepInput
import com.learnrun.core.domain.onboarding.ReminderOutcome
import com.learnrun.core.domain.onboarding.RunAnswerChoice
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.onboarding.FakeOnboardingRepository
import com.learnrun.core.fixtures.onboarding.OnboardingFixtures
import com.learnrun.feature.onboarding.frequency.FrequencyRoute
import com.learnrun.feature.onboarding.frequency.FrequencyTestTags
import com.learnrun.feature.onboarding.frequency.FrequencyViewModel
import com.learnrun.feature.onboarding.goal.GoalRoute
import com.learnrun.feature.onboarding.goal.GoalTestTags
import com.learnrun.feature.onboarding.goal.GoalViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Duration
import java.time.ZoneId

// T082. quickstart 6-1, SC-006. 저장소(앱을 꺼도 남는 Room 역할)만 두고 ViewModel·화면을 새로 만들어 재실행을 흉내 낸다.
// feature 모듈에는 Hilt 테스트 구성이 없어 graph 전체 대신, graph가 쓰는 재개 판단(OnboardingResumeViewModel)과 단계 화면을 직접 그린다.
@RunWith(AndroidJUnit4::class)
class OnboardingResumeTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val clock = FixedClock(OnboardingFixtures.STARTED_AT, ZoneId.of("Asia/Seoul"))
    private val profiles = InMemoryProfileRepository(OnboardingFixtures.USER_ID, clock, SeededIdGenerator(1))
    private val onboarding = FakeOnboardingRepository(profiles)
    private val thirtyMinutes = Duration.ofMinutes(30).toMillis()

    private fun save(vararg inputs: OnboardingStepInput) = runBlocking { inputs.forEach { onboarding.saveStep(it) } }

    private val experience = OnboardingStepInput.ExperienceAnswer(Experience.NEW)
    private val runAnswer = OnboardingStepInput.RunAnswer(RunAnswerChoice.FROM_5_TO_10)
    private val goal =
        OnboardingStepInput.GoalAnswer(
            axis = Axis.DURATION,
            goal = ProfilePatch(axis = Patch.Set(Axis.DURATION), goal = Patch.Set(Goal(Axis.DURATION, durationMs = thirtyMinutes))),
            currentWeightKg = null,
            recommendedAxis = Axis.DURATION,
        )

    /** 재실행: 새 OnboardingResumeViewModel이 처음 내보내는 이어 갈 단계. */
    private fun resumeAfterRestart(): ResumeTarget =
        runBlocking {
            OnboardingResumeViewModel(onboarding).target.firstOrNull { it != ResumeTarget.Loading } ?: ResumeTarget.Loading
        }

    @Test
    fun goalSavedThenKilledResumesAtWeeklyFrequency() {
        save(experience, runAnswer, goal)

        assertEquals(ResumeTarget.Step(OnboardingStep.WEEKLY_FREQUENCY), resumeAfterRestart())

        val viewModel = FrequencyViewModel(onboarding, profiles)
        composeRule.setContent { LearnRunTheme { FrequencyRoute(viewModel, onNext = {}) } }
        composeRule.onNodeWithTag(FrequencyTestTags.COUNT).performScrollTo().assertTextEquals("2")
    }

    @Test
    fun earlierAnswersAreKeptAfterRestart() {
        save(experience, runAnswer, goal)

        val profile = runBlocking { profiles.observe().first() }
        assertEquals(Experience.NEW, profile.experience)
        assertEquals(RunAnswerChoice.FROM_5_TO_10.minutes, profile.continuousRunAnswerMinutes)
        assertEquals(Goal(Axis.DURATION, durationMs = thirtyMinutes), profile.goal)

        // 주간 빈도에서 뒤로 가면 다시 만든 목표 화면이 저장한 값을 보여 준다.
        val viewModel = GoalViewModel(onboarding, profiles)
        composeRule.setContent { LearnRunTheme { GoalRoute(viewModel, onNext = {}) } }
        composeRule.onNodeWithTag(GoalTestTags.axis(Axis.DURATION)).performScrollTo().assertIsSelected()
        composeRule.onNodeWithTag(GoalTestTags.DURATION_INPUT).performScrollTo().assertTextContains("30")
    }

    @Test
    fun eachSavedStepResumesAtTheNextOne() {
        assertEquals(ResumeTarget.Step(OnboardingStep.EXPERIENCE), resumeAfterRestart())

        save(experience)
        assertEquals(ResumeTarget.Step(OnboardingStep.RUN_ANSWER), resumeAfterRestart())

        save(runAnswer)
        assertEquals(ResumeTarget.Step(OnboardingStep.GOAL), resumeAfterRestart())

        save(goal, OnboardingStepInput.WeeklyFrequencyAnswer(count = 3, recommended = 2))
        assertEquals(ResumeTarget.Step(OnboardingStep.REMINDER), resumeAfterRestart())

        // 알림 결과까지 저장하고 완료 처리 전에 꺼졌으면 graph가 알림 단계부터 다시 보여 준다(OnboardingNavGraph ResumeRoute).
        save(OnboardingStepInput.ReminderAnswer(ReminderOutcome.SKIPPED))
        assertEquals(ResumeTarget.Step(OnboardingStep.COMPLETED), resumeAfterRestart())

        runBlocking { onboarding.complete() }
        assertEquals(ResumeTarget.Completed, resumeAfterRestart())
    }
}
