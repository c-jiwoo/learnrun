package com.learnrun.feature.onboarding.goal

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.onboarding.GoalInputValidator
import com.learnrun.core.domain.onboarding.GoalValidationCode
import com.learnrun.core.domain.onboarding.GoalViolation
import com.learnrun.core.domain.onboarding.OnboardingStep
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
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.LocalDate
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
    fun `시간 칸은 240을 넘는 값과 네 번째 자리를 받지 않는다`() =
        runTest {
            val viewModel = viewModel()

            listOf("9", "99", "999").forEach(viewModel::changeDuration)
            assertEquals("99", viewModel.state.value.durationMinutes)

            viewModel.changeDuration("")
            listOf("2", "24", "245").forEach(viewModel::changeDuration)
            assertEquals("24", viewModel.state.value.durationMinutes)

            viewModel.changeDuration("240")
            viewModel.changeDuration("2400")
            viewModel.changeDuration("12345678901234567890")
            assertEquals("240", viewModel.state.value.durationMinutes)
        }

    @Test
    fun `시간 칸에서 초점이 빠지면 5분 단위와 10~240분으로 맞춘다`() =
        runTest {
            val viewModel = viewModel()

            viewModel.changeDuration("33")
            viewModel.snapDuration()
            assertEquals("35", viewModel.state.value.durationMinutes)

            viewModel.changeDuration("3")
            viewModel.snapDuration()
            assertEquals("10", viewModel.state.value.durationMinutes)

            viewModel.changeDuration("118")
            viewModel.snapDuration()
            assertEquals("120", viewModel.state.value.durationMinutes)
            viewModel.submit()

            val saved = onboarding.saved.single() as OnboardingStepInput.GoalAnswer
            assertEquals(Patch.Set(Goal(Axis.DURATION, durationMs = 120L * 60_000)), saved.goal.goal)
        }

    @Test
    fun `거리 칸은 42_195km를 넘는 값을 받지 않고 초점이 빠지면 0_1km 단위로 맞춘다`() =
        runTest {
            val viewModel = viewModel(Experience.CURRENT)

            listOf("4", "43").forEach(viewModel::changeDistance)
            assertEquals("4", viewModel.state.value.distanceKm)

            listOf("2", "2.", "2.3").forEach(viewModel::changeDistance)
            viewModel.snapDistance()
            assertEquals("2.3", viewModel.state.value.distanceKm)

            viewModel.changeDistance("5.26")
            viewModel.snapDistance()
            assertEquals("5.3", viewModel.state.value.distanceKm)

            // 0.1km로 맞춘 값이 42.195km를 넘으면 풀로 둔다.
            viewModel.changeDistance("42.18")
            viewModel.snapDistance()
            assertEquals("42.195", viewModel.state.value.distanceKm)

            viewModel.changeDistance("0.2")
            viewModel.snapDistance()
            assertEquals("1", viewModel.state.value.distanceKm)

            // 하프·풀은 프리셋과 같은 값이라 그대로 둔다.
            viewModel.changeDistance("21.0975")
            viewModel.snapDistance()
            assertEquals("21.0975", viewModel.state.value.distanceKm)
        }

    @Test
    fun `목표 기록만 넣으면 고정 거리가 필수가 되고 비어 있는 동안 다음을 잠근다`() =
        runTest {
            val viewModel = viewModel(Experience.CURRENT)
            assertEquals(emptySet<GoalRequiredField>(), viewModel.state.value.requiredFields())
            assertNull(viewModel.state.value.missingRequired())

            viewModel.changeRecordMinutes("28")
            assertEquals(setOf(GoalRequiredField.DISTANCE), viewModel.state.value.requiredFields())
            assertEquals(GoalRequiredField.DISTANCE, viewModel.state.value.missingRequired())

            viewModel.choosePreset(5_000.0)
            assertNull(viewModel.state.value.missingRequired())
        }

    @Test
    fun `목표 거리만 넣으면 고정 시간이 필수가 된다`() =
        runTest {
            val viewModel = viewModel()

            viewModel.changeTargetDistance("5")
            assertEquals(GoalRequiredField.DURATION, viewModel.state.value.missingRequired())

            viewModel.changeDuration("30")
            assertNull(viewModel.state.value.missingRequired())
        }

    @Test
    fun `거리 칸은 점으로 시작하는 값과 점 두 개를 받지 않는다`() =
        runTest {
            val viewModel = viewModel(Experience.CURRENT)

            viewModel.changeDistance(".")
            assertEquals("", viewModel.state.value.distanceKm)

            listOf("5", "5.", "5..").forEach(viewModel::changeDistance)
            assertEquals("5.", viewModel.state.value.distanceKm)
        }

    @Test
    fun `기록 분 칸은 632분을 넘는 값과 네 번째 자리를 받지 않는다`() =
        runTest {
            val viewModel = viewModel()
            viewModel.selectAxis(Axis.DISTANCE)
            viewModel.choosePreset(5_000.0)

            listOf("1", "15", "153", "1537").forEach(viewModel::changeRecordMinutes)
            assertEquals("153", viewModel.state.value.recordMinutes)
            viewModel.submit()

            assertEquals(listOf(GoalViolation(GoalValidationCode.TARGET_TIME_OUT_OF_RANGE, "goal.targetTimeMs")), viewModel.violations())
            assertEquals(emptyList<OnboardingStepInput>(), onboarding.saved)

            viewModel.changeRecordMinutes("")
            listOf("6", "63", "633").forEach(viewModel::changeRecordMinutes)
            assertEquals("63", viewModel.state.value.recordMinutes)
        }

    @Test
    fun `기록 초는 59를 넘는 값을 받지 않는다`() =
        runTest {
            val viewModel = viewModel()
            viewModel.selectAxis(Axis.DISTANCE)
            viewModel.choosePreset(5_000.0)

            viewModel.changeRecordMinutes("30")
            listOf("7", "75").forEach(viewModel::changeRecordSeconds)

            assertEquals("7", viewModel.state.value.recordSeconds)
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
    fun `예전 기록 줄이기 프로필은 거리 고정 + 목표 기록으로 보여 주고 다시 저장하면 거리 고정이다`() =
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
            val viewModel = GoalViewModel(savedGoal, profiles)

            val state = viewModel.state.value
            assertEquals(Axis.DISTANCE, state.axis)
            assertEquals("21.0975", state.distanceKm)
            assertEquals("118", state.recordMinutes)
            assertEquals("05", state.recordSeconds)

            viewModel.submit()

            val saved = savedGoal.saved.single() as OnboardingStepInput.GoalAnswer
            assertEquals(Axis.DISTANCE, saved.axis)
            assertEquals(Patch.Set(Axis.DISTANCE), saved.goal.axis)
            assertEquals(Patch.Set(null), saved.goal.targetDistanceMeters)
            assertEquals(
                Patch.Set(Goal(Axis.DISTANCE, distanceMeters = 21_097.5, targetTimeMs = (118L * 60 + 5) * 1_000)),
                saved.goal.goal,
            )
        }

    @Test
    fun `목표 종류는 시간 고정·거리 고정 두 개다`() {
        assertEquals(listOf(Axis.DURATION, Axis.DISTANCE), GoalViewModel.FIXED_GOAL_AXES)
    }

    @Test
    fun `시간 고정은 고정 시간과 목표 거리를 함께 저장한다`() =
        runTest {
            val viewModel = viewModel()

            viewModel.changeDuration("30")
            viewModel.changeTargetDistance("5.5")
            viewModel.submit()

            val saved = onboarding.saved.single() as OnboardingStepInput.GoalAnswer
            assertEquals(Axis.DURATION, saved.axis)
            assertEquals(Patch.Set(Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 5_500.0)), saved.goal.goal)
            assertEquals(Patch.Set(null), saved.goal.targetDistanceMeters)
        }

    @Test
    fun `시간 고정 목표 거리는 소수 한 자리까지만 받는다`() =
        runTest {
            val viewModel = viewModel()

            listOf("1", "12", "12.", "12.3", "12.34").forEach(viewModel::changeTargetDistance)

            assertEquals("12.3", viewModel.state.value.targetDistanceKm)
        }

    @Test
    fun `고정 시간 안에 세계 기록보다 먼 목표 거리는 받지 않는다`() =
        runTest {
            val viewModel = viewModel()

            viewModel.changeDuration("30")
            viewModel.changeTargetDistance("15")
            viewModel.submit()

            assertEquals(listOf(GoalViolation(GoalValidationCode.TARGET_TIME_OUT_OF_RANGE, "goal.distanceMeters")), viewModel.violations())
            assertEquals(emptyList<OnboardingStepInput>(), onboarding.saved)
        }

    @Test
    fun `목표 거리 0은 받지 않는다`() =
        runTest {
            val viewModel = viewModel()

            viewModel.changeDuration("30")
            viewModel.changeTargetDistance("0")
            viewModel.submit()

            assertEquals(listOf(GoalViolation(GoalValidationCode.TARGET_TIME_OUT_OF_RANGE, "goal.distanceMeters")), viewModel.violations())
            assertTrue(viewModel.state.value.targetDistanceTooShort())
        }

    @Test
    fun `거리 고정은 고정 거리와 목표 기록을 함께 저장한다`() =
        runTest {
            val viewModel = viewModel(Experience.CURRENT)

            viewModel.choosePreset(5_000.0)
            viewModel.changeRecordMinutes("28")
            viewModel.submit()

            val saved = onboarding.saved.single() as OnboardingStepInput.GoalAnswer
            assertEquals(Axis.DISTANCE, saved.axis)
            assertEquals(Patch.Set(Goal(Axis.DISTANCE, distanceMeters = 5_000.0, targetTimeMs = 28L * 60_000)), saved.goal.goal)
            assertEquals(Patch.Set(null), saved.goal.targetDistanceMeters)
        }

    @Test
    fun `고정 시간을 비우고 목표 거리만 넣으면 고정값을 정하라고 막는다`() =
        runTest {
            val viewModel = viewModel()

            viewModel.changeTargetDistance("5")
            viewModel.submit()

            assertEquals(listOf(GoalViolation(GoalInputValidator.FIXED_VALUE_REQUIRED, "goal.durationMs")), viewModel.violations())
            assertEquals(emptyList<OnboardingStepInput>(), onboarding.saved)
        }

    @Test
    fun `고정 거리를 비우고 목표 기록만 넣으면 고정값을 정하라고 막는다`() =
        runTest {
            val viewModel = viewModel(Experience.CURRENT)

            viewModel.changeRecordMinutes("28")
            viewModel.submit()

            assertEquals(listOf(GoalViolation(GoalInputValidator.FIXED_VALUE_REQUIRED, "goal.distanceMeters")), viewModel.violations())
            assertEquals(emptyList<OnboardingStepInput>(), onboarding.saved)
        }

    @Test
    fun `고정값과 최종 목표를 모두 비우면 goal 없이 저장한다`() =
        runTest {
            val viewModel = viewModel(Experience.CURRENT)

            viewModel.submit()

            val saved = onboarding.saved.single() as OnboardingStepInput.GoalAnswer
            assertEquals(Axis.DISTANCE, saved.axis)
            assertEquals(Patch.Set(null), saved.goal.goal)
        }

    @Test
    fun `다른 축 칸에 남은 값은 저장하지 않는다`() =
        runTest {
            val viewModel = viewModel()

            viewModel.changeTargetDistance("5")
            viewModel.selectAxis(Axis.DISTANCE)
            viewModel.choosePreset(10_000.0)
            viewModel.submit()

            val saved = onboarding.saved.single() as OnboardingStepInput.GoalAnswer
            assertEquals(Patch.Set(Goal(Axis.DISTANCE, distanceMeters = 10_000.0)), saved.goal.goal)
        }

    @Test
    fun `저장한 시간 고정 값을 다시 열면 고정 시간과 목표 거리를 보여 준다`() =
        runTest {
            profiles.patch(
                ProfilePatch(
                    experience = Patch.Set(Experience.NEW),
                    axis = Patch.Set(Axis.DURATION),
                    goal = Patch.Set(Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 5_500.0)),
                ),
            )
            val savedGoal = FakeOnboardingRepository(profiles, OnboardingFixtures.interruptedAt(OnboardingStep.GOAL).progress)

            val state = GoalViewModel(savedGoal, profiles).state.value

            assertEquals(Axis.DURATION, state.axis)
            assertEquals("30", state.durationMinutes)
            assertEquals("5.5", state.targetDistanceKm)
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
            val notSaved = FakeOnboardingRepository(profiles, OnboardingFixtures.interruptedAt(OnboardingStep.EXPERIENCE).progress)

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
    fun `예전에 체중 줄이기를 저장했으면 목표 값 없는 시간을 고른 것으로 보여 준다`() =
        runTest {
            profiles.patch(
                ProfilePatch(
                    experience = Patch.Set(Experience.PAST),
                    axis = Patch.Set(Axis.WEIGHT),
                    goal = Patch.Set(Goal(Axis.WEIGHT, targetWeightKg = 63.0)),
                ),
            )
            val savedGoal = FakeOnboardingRepository(profiles, OnboardingFixtures.interruptedAt(OnboardingStep.GOAL).progress)

            val state = GoalViewModel(savedGoal, profiles).state.value

            assertEquals(Axis.DURATION, state.axis)
            assertEquals("", state.durationMinutes)
        }
}
