package com.learnrun.feature.onboarding.goal

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.onboarding.GoalValidationCode
import com.learnrun.core.domain.onboarding.GoalViolation
import com.learnrun.core.domain.onboarding.OnboardingStepInput
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.onboarding.FakeOnboardingRepository
import com.learnrun.core.fixtures.onboarding.OnboardingFixtures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.ZoneId

// 리뷰 반영: 숫자로 바꾸지 못하거나 너무 큰 입력이 '비움'으로 저장되지 않게 한다.
@OptIn(ExperimentalCoroutinesApi::class)
class GoalViewModelTest {
    private val clock = FixedClock(OnboardingFixtures.STARTED_AT, ZoneId.of("Asia/Seoul"))
    private val profiles = InMemoryProfileRepository(OnboardingFixtures.USER_ID, clock, SeededIdGenerator(1))
    private val onboarding = FakeOnboardingRepository(profiles)

    @BeforeEach
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    private suspend fun viewModel(experience: Experience = Experience.NEW): GoalViewModel {
        profiles.patch(ProfilePatch(experience = Patch.Set(experience)))
        return GoalViewModel(onboarding, profiles)
    }

    private fun GoalViewModel.violations() = state.value.violations

    @Test
    fun `시간 칸은 세 자리까지만 받아 아주 큰 수도 범위 밖으로 막는다`() =
        runTest {
            val viewModel = viewModel()

            viewModel.changeDuration("12345678901234567890")
            viewModel.submit()

            assertEquals("123", viewModel.state.value.durationMinutes)
            assertEquals(listOf(GoalViolation(GoalValidationCode.DURATION_OUT_OF_RANGE, "goal.durationMs")), viewModel.violations())
            assertEquals(emptyList<OnboardingStepInput>(), onboarding.saved)
        }

    @Test
    fun `거리 칸에 점만 있으면 비운 값으로 보지 않는다`() =
        runTest {
            val viewModel = viewModel(Experience.CURRENT)

            viewModel.changeDistance(".")
            viewModel.submit()

            assertEquals(listOf(GoalViolation(GoalValidationCode.DISTANCE_OUT_OF_RANGE, "goal.distanceMeters")), viewModel.violations())
            assertEquals(emptyList<OnboardingStepInput>(), onboarding.saved)
        }

    @Test
    fun `기록 분 칸은 세 자리까지만 받아 곱셈이 넘치지 않는다`() =
        runTest {
            val viewModel = viewModel()
            viewModel.selectAxis(Axis.RECORD)
            viewModel.choosePreset(5_000.0)

            viewModel.changeRecordMinutes("153722867280912930")
            viewModel.submit()

            assertEquals("153", viewModel.state.value.recordMinutes)
            assertEquals(listOf(GoalViolation(GoalValidationCode.TARGET_TIME_OUT_OF_RANGE, "goal.targetTimeMs")), viewModel.violations())
            assertEquals(emptyList<OnboardingStepInput>(), onboarding.saved)
        }

    @Test
    fun `기록 초가 59를 넘으면 받지 않는다`() =
        runTest {
            val viewModel = viewModel()
            viewModel.selectAxis(Axis.RECORD)
            viewModel.choosePreset(5_000.0)

            viewModel.changeRecordMinutes("30")
            viewModel.changeRecordSeconds("75")
            viewModel.submit()

            assertEquals(listOf(GoalViolation(GoalValidationCode.TARGET_TIME_OUT_OF_RANGE, "goal.targetTimeMs")), viewModel.violations())
            assertEquals(emptyList<OnboardingStepInput>(), onboarding.saved)
        }

    @Test
    fun `하프 프리셋은 소수 오차 없이 저장한다`() =
        runTest {
            val viewModel = viewModel(Experience.CURRENT)

            viewModel.choosePreset(21_097.5)
            viewModel.submit()

            val saved = onboarding.saved.single() as OnboardingStepInput.GoalAnswer
            assertEquals(Patch.Set(Goal(Axis.DISTANCE, distanceMeters = 21_097.5)), saved.goal.goal)
        }
}
