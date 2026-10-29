package com.learnrun.feature.onboarding.reminder

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.onboarding.OnboardingRepository
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.onboarding.FakeOnboardingRepository
import com.learnrun.core.fixtures.onboarding.OnboardingFixtures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.ZoneId

// 리뷰 반영: 완료 조건 거절은 다시 눌러도 같으므로 빠진 값을 묻는 단계로 보내고, 일시적인 실패만 다시 누르게 한다.
@OptIn(ExperimentalCoroutinesApi::class)
class ReminderStepViewModelTest {
    private val clock = FixedClock(OnboardingFixtures.STARTED_AT, ZoneId.of("Asia/Seoul"))
    private val profiles = InMemoryProfileRepository(OnboardingFixtures.USER_ID, clock, SeededIdGenerator(1))
    private val fake = FakeOnboardingRepository(profiles)

    @BeforeEach
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    private fun rejecting(error: DomainError): OnboardingRepository =
        object : OnboardingRepository by fake {
            override suspend fun complete(): DomainResult<Unit> = DomainResult.Failure(error)
        }

    @Test
    fun `빠진 값이 있으면 그 값을 묻는 단계로 보낸다`() =
        runTest {
            val viewModel = ReminderStepViewModel(rejecting(DomainError.Validation("ONBOARDING_INCOMPLETE", "weeklyFrequency")))

            viewModel.onSkip()

            assertEquals(OnboardingStep.WEEKLY_FREQUENCY, viewModel.backToStep.first())
            assertFalse(viewModel.state.value.failed)
        }

    @Test
    fun `체중 줄이기인데 현재 체중이 없으면 목표 단계로 보낸다`() =
        runTest {
            val viewModel = ReminderStepViewModel(rejecting(DomainError.Validation("ONBOARDING_INCOMPLETE", "currentWeightKg")))

            viewModel.onDone()

            assertEquals(OnboardingStep.GOAL, viewModel.backToStep.first())
        }

    @Test
    fun `이전 서버의 축 거절도 목표 단계로 보낸다`() =
        runTest {
            val viewModel = ReminderStepViewModel(rejecting(DomainError.Validation("GOAL_AXIS_UNAVAILABLE", "axis")))

            viewModel.onDone()

            assertEquals(OnboardingStep.GOAL, viewModel.backToStep.first())
        }

    @Test
    fun `저장이 일시적으로 실패하면 다시 누르게 하고 다시 누르면 완료한다`() =
        runTest {
            fake.failNext = DomainError.Offline
            val viewModel = ReminderStepViewModel(fake)

            viewModel.onSkip()
            assertTrue(viewModel.state.value.failed)

            viewModel.onSkip()
            viewModel.completed.first()
            assertFalse(viewModel.state.value.failed)
            assertTrue(fake.observeCompleted().first())
        }

    @Test
    fun `완료 조건 field마다 단계가 있다`() {
        val fields = listOf("experience", "continuousRunAnswerMinutes", "axis", "targetDistanceMeters", "weeklyFrequency")
        assertEquals(
            listOf(
                OnboardingStep.EXPERIENCE,
                OnboardingStep.RUN_ANSWER,
                OnboardingStep.GOAL,
                OnboardingStep.GOAL,
                OnboardingStep.WEEKLY_FREQUENCY,
            ),
            fields.map(ReminderStepViewModel::stepFor),
        )
    }
}
