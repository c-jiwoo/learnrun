package com.learnrun.feature.onboarding.goal

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.onboarding.GoalValidationCode
import com.learnrun.core.domain.onboarding.GoalViolation
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.core.domain.onboarding.OnboardingStepInput
import com.learnrun.core.domain.onboarding.port.HealthWeightReader
import com.learnrun.core.domain.onboarding.port.WeightReading
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.onboarding.FakeHealthWeightReader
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
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneId
import java.util.Optional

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

    @Test
    fun `저장한 기록 줄이기 값을 다시 열면 거리와 분·초를 그대로 보여 준다`() =
        runTest {
            profiles.patch(
                ProfilePatch(
                    experience = Patch.Set(Experience.PAST),
                    axis = Patch.Set(Axis.RECORD),
                    targetDistanceMeters = Patch.Set(21_097.5),
                    goal = Patch.Set(Goal(Axis.RECORD, distanceMeters = 21_097.5, targetTimeMs = (118L * 60 + 5) * 1_000)),
                ),
            )
            val savedGoal = FakeOnboardingRepository(profiles, OnboardingFixtures.interruptedAt(OnboardingStep.GOAL).progress)

            val state = GoalViewModel(savedGoal, profiles).state.value

            assertEquals(Axis.RECORD, state.axis)
            assertEquals("21.0975", state.distanceKm)
            assertEquals("118", state.recordMinutes)
            assertEquals("05", state.recordSeconds)
        }

    @Test
    fun `목표 단계를 저장하기 전에는 프로필에 축이 있어도 경험별 추천 축으로 시작한다`() =
        runTest {
            profiles.patch(
                ProfilePatch(
                    experience = Patch.Set(Experience.NEW),
                    axis = Patch.Set(Axis.RECORD),
                    targetDistanceMeters = Patch.Set(5_000.0),
                    goal = Patch.Set(Goal(Axis.RECORD, distanceMeters = 5_000.0)),
                ),
            )
            val notSaved = FakeOnboardingRepository(profiles, OnboardingFixtures.interruptedAt(OnboardingStep.RUN_ANSWER).progress)

            val state = GoalViewModel(notSaved, profiles).state.value

            assertEquals(Axis.DURATION, state.axis)
            assertEquals("", state.distanceKm)
        }

    @Test
    fun `하프와 풀을 직접 입력해도 프리셋과 같은 값으로 저장한다`() =
        runTest {
            listOf("21.0975" to 21_097.5, "42.195" to 42_195.0).forEach { (typed, meters) ->
                val repository = FakeOnboardingRepository(profiles)
                profiles.patch(ProfilePatch(experience = Patch.Set(Experience.CURRENT)))
                val viewModel = GoalViewModel(repository, profiles)

                viewModel.changeDistance(typed)
                viewModel.submit()

                val saved = repository.saved.single() as OnboardingStepInput.GoalAnswer
                assertEquals(Patch.Set(Goal(Axis.DISTANCE, distanceMeters = meters)), saved.goal.goal, typed)
            }
        }

    @Test
    fun `체중 줄이기는 현재 체중 없이 저장하지 않는다`() =
        runTest {
            val viewModel = viewModel()
            viewModel.selectAxis(Axis.WEIGHT)
            viewModel.changeTargetWeight("63")

            viewModel.submit()

            assertEquals(
                listOf(GoalViolation(GoalValidationCode.CURRENT_WEIGHT_REQUIRED, "currentWeightKg")),
                viewModel.state.value.weight.violations,
            )
            assertEquals(emptyList<OnboardingStepInput>(), onboarding.saved)
        }

    @Test
    fun `체중 줄이기는 현재 체중을 목표와 함께 저장한다`() =
        runTest {
            val viewModel = viewModel()
            viewModel.selectAxis(Axis.WEIGHT)
            viewModel.changeCurrentWeight("70")
            viewModel.changeTargetWeight("63")

            viewModel.submit()

            val saved = onboarding.saved.single() as OnboardingStepInput.GoalAnswer
            assertEquals(Axis.WEIGHT, saved.axis)
            assertEquals(70.0, saved.currentWeightKg)
            assertEquals(Patch.Set(Goal(Axis.WEIGHT, targetWeightKg = 63.0)), saved.goal.goal)
        }

    @Test
    fun `주당 1kg 넘는 감량은 한 번 알리고 다시 누르면 저장한다`() =
        runTest {
            val viewModel = viewModel()
            viewModel.selectAxis(Axis.WEIGHT)
            viewModel.changeCurrentWeight("70")
            viewModel.changeTargetWeight("60")
            viewModel.changePeriodWeeks("4")

            viewModel.submit()
            assertTrue(viewModel.state.value.weight.warningShown)
            assertEquals(emptyList<OnboardingStepInput>(), onboarding.saved)

            viewModel.submit()
            assertEquals(1, onboarding.saved.size)
        }

    @Test
    fun `Health Connect 최근 체중을 현재 체중 기본값으로 채운다`() =
        runTest {
            profiles.patch(ProfilePatch(experience = Patch.Set(Experience.NEW)))
            val reader = FakeHealthWeightReader(WeightReading(69.8, LocalDate.of(2026, 10, 28)))

            val weight = GoalViewModel(onboarding, profiles, Optional.of(reader)).state.value.weight

            assertEquals("69.8", weight.currentKg)
            assertEquals(LocalDate.of(2026, 10, 28), weight.defaultMeasuredOn)
        }

    @Test
    fun `저장한 체중 줄이기 값을 다시 열면 체중 칸을 채운다`() =
        runTest {
            profiles.patch(
                ProfilePatch(
                    experience = Patch.Set(Experience.PAST),
                    axis = Patch.Set(Axis.WEIGHT),
                    goal = Patch.Set(Goal(Axis.WEIGHT, targetWeightKg = 63.0, periodWeeks = 8)),
                    currentWeightKg = Patch.Set(70.0),
                ),
            )
            val savedGoal = FakeOnboardingRepository(profiles, OnboardingFixtures.interruptedAt(OnboardingStep.GOAL).progress)
            val reader = FakeHealthWeightReader(WeightReading(69.8, LocalDate.of(2026, 10, 28)))

            val state = GoalViewModel(savedGoal, profiles, Optional.of(reader)).state.value

            assertEquals(Axis.WEIGHT, state.axis)
            assertEquals("70", state.weight.currentKg)
            assertEquals("63", state.weight.targetKg)
            assertEquals("8", state.weight.periodWeeks)
            assertNull(state.weight.defaultMeasuredOn)
        }

    @Test
    fun `목표 단계를 저장하기 전이라도 프로필 체중이 있으면 Health Connect 기본값보다 먼저 쓴다`() =
        runTest {
            profiles.patch(ProfilePatch(experience = Patch.Set(Experience.NEW), currentWeightKg = Patch.Set(70.0)))
            val notSaved = FakeOnboardingRepository(profiles, OnboardingFixtures.interruptedAt(OnboardingStep.RUN_ANSWER).progress)
            val reader = FakeHealthWeightReader(WeightReading(69.8, LocalDate.of(2026, 10, 28)))

            val state = GoalViewModel(notSaved, profiles, Optional.of(reader)).state.value

            assertEquals(Axis.DURATION, state.axis)
            assertEquals("70", state.weight.currentKg)
            assertNull(state.weight.defaultMeasuredOn)
        }

    @Test
    fun `Health Connect 읽기가 실패해도 화면을 띄우고 기본값만 비운다`() =
        runTest {
            profiles.patch(ProfilePatch(experience = Patch.Set(Experience.NEW)))
            val failing =
                object : HealthWeightReader {
                    override suspend fun latest(): WeightReading? = throw IllegalStateException("Health Connect unavailable")
                }

            val state = GoalViewModel(onboarding, profiles, Optional.of(failing)).state.value

            assertTrue(state.loaded)
            assertEquals("", state.weight.currentKg)
            assertNull(state.weight.defaultMeasuredOn)
        }

    @Test
    fun `축을 바꿨다가 체중 줄이기로 돌아오면 위반과 경고를 다시 보여 준다`() =
        runTest {
            val viewModel = viewModel()
            viewModel.selectAxis(Axis.WEIGHT)
            viewModel.changeCurrentWeight("70")
            viewModel.changeTargetWeight("60")
            viewModel.changePeriodWeeks("4")
            viewModel.submit()
            assertTrue(viewModel.state.value.weight.warningShown)

            viewModel.selectAxis(Axis.DURATION)
            assertFalse(viewModel.state.value.weight.warningShown)
            assertEquals(emptyList<GoalViolation>(), viewModel.state.value.weight.violations)

            viewModel.selectAxis(Axis.WEIGHT)
            viewModel.submit()
            assertTrue(viewModel.state.value.weight.warningShown)
            assertEquals(emptyList<OnboardingStepInput>(), onboarding.saved)
        }
}
