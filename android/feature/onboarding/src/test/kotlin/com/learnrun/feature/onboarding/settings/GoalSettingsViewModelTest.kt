package com.learnrun.feature.onboarding.settings

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.GoalChangeField
import com.learnrun.core.domain.model.GoalChangeValue
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.onboarding.GoalValidationCode
import com.learnrun.core.domain.onboarding.GoalViolation
import com.learnrun.core.domain.port.GoalChangeInput
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.onboarding.FakeGoalSettingsRepository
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
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

// 리뷰 반영: 예약을 취소하면 편집 칸도 되돌려, 다른 항목만 바꿔 저장할 때 취소한 예약이 다시 생기지 않게 한다.
@OptIn(ExperimentalCoroutinesApi::class)
class GoalSettingsViewModelTest {
    private val clock = FixedClock(Instant.parse("2026-10-21T01:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val profiles = InMemoryProfileRepository(OnboardingFixtures.USER_ID, clock, SeededIdGenerator(1))
    private val settings = FakeGoalSettingsRepository(profiles)

    @BeforeEach
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    private suspend fun given(vararg reserved: GoalChangeValue) {
        val profile = OnboardingFixtures.withGoal(UserProfile.initial(OnboardingFixtures.USER_ID), Axis.DURATION)
        profiles.patch(ProfilePatch(axis = Patch.Set(profile.axis), goal = Patch.Set(profile.goal), weeklyFrequency = Patch.Set(2)))
        reserved.forEach { profiles.reserveChange(GoalChangeInput(it)) }
        settings.stage.value = stage
    }

    private suspend fun pendingFields() =
        settings
            .observe()
            .first()
            .pending
            .map { it.field }
            .toSet()

    private suspend fun pendingId(field: GoalChangeField) =
        settings
            .observe()
            .first()
            .pending
            .single { it.field == field }
            .id

    @Test
    fun `체중 줄이기로 바꾸면 현재 체중을 먼저 받고 함께 저장한다`() =
        runTest {
            given()
            val vm = GoalSettingsViewModel(settings, clock)
            vm.selectAxis(Axis.WEIGHT)
            vm.changeTargetWeight("63")

            vm.submit()
            assertEquals(
                listOf(GoalViolation(GoalValidationCode.CURRENT_WEIGHT_REQUIRED, "currentWeightKg")),
                vm.state.value.goal.weight.violations,
            )
            assertTrue(settings.applied.isEmpty())

            vm.changeCurrentWeight("70")
            vm.submit()

            val profile = profiles.observe().first()
            assertEquals(Axis.WEIGHT, profile.axis)
            assertEquals(Goal(Axis.WEIGHT, targetWeightKg = 63.0), profile.goal)
            assertEquals(listOf(70.0), settings.weights)
            assertEquals(GoalSettingsSaved.Applied, vm.state.value.saved)
        }

    @Test
    fun `프로필과 같은 현재 체중이면 체중 기록을 또 만들지 않는다`() =
        runTest {
            given()
            profiles.patch(ProfilePatch(currentWeightKg = Patch.Set(70.0)))
            val vm = GoalSettingsViewModel(settings, clock)
            vm.selectAxis(Axis.WEIGHT)

            assertEquals("70", vm.state.value.goal.weight.currentKg)
            vm.submit()

            assertEquals(Axis.WEIGHT, profiles.observe().first().axis)
            assertTrue(settings.weights.isEmpty())
        }

    @Test
    fun `체중 줄이기를 유지하고 현재 체중만 바꿔도 체중을 저장하고 적용됐다고 알린다`() =
        runTest {
            given()
            profiles.patch(
                ProfilePatch(
                    axis = Patch.Set(Axis.WEIGHT),
                    goal = Patch.Set(Goal(Axis.WEIGHT, targetWeightKg = 63.0)),
                    currentWeightKg = Patch.Set(70.0),
                ),
            )
            val vm = GoalSettingsViewModel(settings, clock)

            vm.changeCurrentWeight("71")
            vm.submit()

            val profile = profiles.observe().first()
            assertEquals(Axis.WEIGHT, profile.axis)
            assertEquals(Goal(Axis.WEIGHT, targetWeightKg = 63.0), profile.goal)
            assertEquals(71.0, profile.currentWeightKg)
            assertEquals(listOf(71.0), settings.weights)
            assertEquals(GoalSettingsSaved.Applied, vm.state.value.saved)
        }

    @Test
    fun `주간 빈도 예약을 취소해도 편집 중인 목표를 유지하고 다시 예약하지 않는다`() =
        runTest {
            given(GoalChangeValue.WeeklyFrequency(3))
            val vm = GoalSettingsViewModel(settings, clock)
            vm.selectAxis(Axis.DISTANCE)
            vm.changeDistance("5")
            vm.cancel(pendingId(GoalChangeField.WEEKLY_FREQUENCY))
            assertEquals(2, vm.state.value.weeklyFrequency)
            assertEquals(Axis.DISTANCE, vm.state.value.goal.axis)
            assertEquals(GoalSettingsSaved.Cancelled, vm.state.value.saved)
            vm.submit()
            assertTrue(pendingFields().isEmpty())
            assertEquals(Axis.DISTANCE, profiles.observe().first().axis)
            assertEquals(GoalSettingsSaved.Applied, vm.state.value.saved)
        }

    @Test
    fun `이전 축과 목표 예약은 표시하거나 입력에 반영하지 않고 저장할 때 취소한다`() =
        runTest {
            given(
                GoalChangeValue.AxisValue(Axis.DISTANCE),
                GoalChangeValue.GoalValue(Goal(Axis.DISTANCE, distanceMeters = 5_000.0)),
                GoalChangeValue.WeeklyFrequency(4),
            )
            val vm = GoalSettingsViewModel(settings, clock)
            assertEquals(Axis.DURATION, vm.state.value.goal.axis)
            assertEquals("30", vm.state.value.goal.durationMinutes)
            assertEquals(4, vm.state.value.weeklyFrequency)
            assertEquals(
                listOf(GoalChangeField.WEEKLY_FREQUENCY),
                vm.state.value.pending
                    .map { it.field },
            )
            vm.submit()
            assertEquals(setOf(GoalChangeField.WEEKLY_FREQUENCY), pendingFields())
            assertEquals(Axis.DURATION, profiles.observe().first().axis)
        }

    @Test
    fun `이전 축 예약을 화면에서 개별 취소하지 않는다`() =
        runTest {
            given(GoalChangeValue.AxisValue(Axis.DISTANCE))
            val vm = GoalSettingsViewModel(settings, clock)
            vm.cancel(pendingId(GoalChangeField.AXIS))
            assertEquals(setOf(GoalChangeField.AXIS), pendingFields())
            assertTrue(settings.applied.isEmpty())
        }

    @Test
    fun `스테이지가 있어도 축과 빈 목표를 즉시 저장한다`() =
        runTest {
            given()
            val vm = GoalSettingsViewModel(settings, clock)
            vm.selectAxis(Axis.DISTANCE)
            vm.submit()
            val profile = profiles.observe().first()
            assertEquals(Axis.DISTANCE, profile.axis)
            assertEquals(null, profile.goal)
            assertEquals(GoalSettingsSaved.Applied, vm.state.value.saved)
            assertTrue(
                vm.state.value.goal.violations
                    .isEmpty(),
            )
            assertTrue(pendingFields().isEmpty())
        }

    @Test
    fun `목표와 주간 빈도를 함께 저장하면 즉시 적용과 예약 결과를 함께 알린다`() =
        runTest {
            given()
            val vm = GoalSettingsViewModel(settings, clock)
            vm.changeDuration("40")
            vm.increase()
            vm.submit()
            assertEquals(GoalSettingsSaved.Reserved(LocalDate.of(2026, 10, 26), appliedImmediately = true), vm.state.value.saved)
            assertEquals(
                Duration.ofMinutes(40).toMillis(),
                profiles
                    .observe()
                    .first()
                    .goal!!
                    .durationMs,
            )
            assertEquals(2, profiles.observe().first().weeklyFrequency)
            assertEquals(setOf(GoalChangeField.WEEKLY_FREQUENCY), pendingFields())
        }

    @Test
    fun `주간 빈도만 저장하면 예약 결과만 알린다`() =
        runTest {
            given()
            val vm = GoalSettingsViewModel(settings, clock)
            vm.increase()
            vm.submit()
            assertEquals(GoalSettingsSaved.Reserved(LocalDate.of(2026, 10, 26)), vm.state.value.saved)
        }

    @Test
    fun `목표만 바꾸면 기존 주간 빈도 예약을 유지하고 즉시 적용을 알린다`() =
        runTest {
            given(GoalChangeValue.WeeklyFrequency(4))
            val vm = GoalSettingsViewModel(settings, clock)
            val before = pendingId(GoalChangeField.WEEKLY_FREQUENCY)
            vm.changeDuration("40")
            vm.submit()
            assertEquals(before, pendingId(GoalChangeField.WEEKLY_FREQUENCY))
            assertEquals(GoalSettingsSaved.Applied, vm.state.value.saved)
        }

    @Test
    fun `변경이 없으면 스테이지 유무와 관계없이 저장하지 않는다`() =
        runTest {
            given()
            for (currentStage in listOf(stage, null)) {
                settings.stage.value = currentStage
                val vm = GoalSettingsViewModel(settings, clock)
                vm.submit()
                assertEquals(GoalSettingsSaved.Unchanged, vm.state.value.saved)
            }
            assertTrue(settings.applied.isEmpty())
        }

    @Test
    fun `스테이지가 없으면 목표와 주간 빈도를 모두 바로 적용한다`() =
        runTest {
            given()
            settings.stage.value = null
            val vm = GoalSettingsViewModel(settings, clock)
            vm.changeDuration("40")
            vm.increase()
            vm.submit()
            assertEquals(3, profiles.observe().first().weeklyFrequency)
            assertEquals(GoalSettingsSaved.Applied, vm.state.value.saved)
            assertTrue(pendingFields().isEmpty())
        }

    private val stage =
        StageState(
            userId = OnboardingFixtures.USER_ID,
            currentStageNumber = 3,
            reachedAt = clock.now().minus(Duration.ofDays(3)),
            axis = Axis.DURATION,
            maintenanceGoal = Goal(Axis.DURATION, durationMs = Duration.ofMinutes(20).toMillis()),
            challengeGoal = Goal(Axis.DURATION, durationMs = Duration.ofMinutes(25).toMillis()),
            targetPace = PaceRange(360.0, 480.0),
            ladderId = id(1),
            firstStageNumber = 1,
            firstStageGoal = Goal(Axis.DURATION, durationMs = Duration.ofMinutes(10).toMillis()),
            assessmentId = id(2),
            weeklyCompletedRuns = 1,
            belongingWeek = LocalDate.of(2026, 10, 19),
        )

    private fun id(n: Int) = Id(UUID.fromString("00000000-0000-4000-8000-%012d".format(n)))
}
