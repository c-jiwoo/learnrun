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
import com.learnrun.feature.onboarding.goal.settingsMissingRequired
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
    fun `스테이지가 있어도 축을 바꾸면 고정값을 채우지 않고 넣은 값을 즉시 저장한다`() =
        runTest {
            given()
            val vm = GoalSettingsViewModel(settings, clock)
            vm.selectAxis(Axis.DISTANCE)
            // 빈 고정값은 기본값으로 채우지 않는다(T199, 2026-11-16).
            assertEquals("", vm.state.value.goal.distanceKm)
            vm.changeDistance("5")
            vm.submit()
            val profile = profiles.observe().first()
            assertEquals(Axis.DISTANCE, profile.axis)
            assertEquals(5_000.0, profile.goal?.distanceMeters)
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
                assertEquals(false, vm.state.value.changed)
                assertEquals(null, vm.state.value.saved)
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

    @Test
    fun `예전에 체중 줄이기를 저장했으면 시간을 고른 것으로 보이고 고정 시간을 넣어 저장하면 시간 목표가 된다`() =
        runTest {
            profiles.patch(ProfilePatch(axis = Patch.Set(Axis.WEIGHT), goal = Patch.Set(Goal(Axis.WEIGHT, targetWeightKg = 63.0))))
            val viewModel = GoalSettingsViewModel(settings, clock)

            assertEquals(Axis.DURATION, viewModel.state.value.goal.axis)
            // 고정 시간은 설정에서 늘 필수라 비운 채로는 저장하지 않는다(T199). 넣으면 시간 목표로 저장한다.
            assertTrue(viewModel.state.value.missingRequired)
            viewModel.changeDuration("30")
            viewModel.submit()

            assertEquals(Axis.DURATION, profiles.observe().first().axis)
        }

    @Test
    fun `주간 빈도 화면에서는 고정값이 비어 있어도 빈 칸으로 두고 주간 빈도만 저장한다`() =
        runTest {
            profiles.patch(ProfilePatch(axis = Patch.Set(Axis.DURATION), weeklyFrequency = Patch.Set(2)))
            settings.stage.value = null
            val vm = GoalSettingsViewModel(settings, clock)
            vm.setGoalEditable(false)

            assertEquals("", vm.state.value.goal.durationMinutes)
            assertEquals(false, vm.state.value.changed)

            vm.increase()
            assertTrue(vm.state.value.changed)
            vm.submit()

            assertEquals(3, profiles.observe().first().weeklyFrequency)
            assertEquals(null, profiles.observe().first().goal)
            assertEquals(false, vm.state.value.changed)
        }

    @Test
    fun `스테이지 뒤 고정 시간을 비우면 채우지 않고 필수 칸이 빈 것으로 본다`() =
        runTest {
            given()
            val stored = Goal(Axis.DURATION, durationMs = Duration.ofMinutes(40).toMillis(), distanceMeters = 6_000.0)
            profiles.patch(ProfilePatch(goal = Patch.Set(stored)))
            val vm = GoalSettingsViewModel(settings, clock)

            vm.changeDuration("")

            // 빈 고정값은 기본값으로 채우지 않는다. 화면은 필수 칸이 비었으니 저장을 잠근다(T199).
            assertEquals("", vm.state.value.goal.durationMinutes)
            assertTrue(
                vm.state.value.goal
                    .settingsMissingRequired(vm.state.value.targetRequired),
            )
        }

    fun `목표 화면에서 고정 시간을 비우고 submit을 불러도 저장하지 않는다`() =
        runTest {
            given()
            val stored = Goal(Axis.DURATION, durationMs = Duration.ofMinutes(40).toMillis(), distanceMeters = 6_000.0)
            profiles.patch(ProfilePatch(goal = Patch.Set(stored)))
            val vm = GoalSettingsViewModel(settings, clock)

            vm.changeDuration("")
            vm.submit()

            // 저장 키가 아닌 경로로 불려도 필수 칸이 비면 저장하지 않는다(T199).
            assertTrue(vm.state.value.missingRequired)
            assertEquals(null, vm.state.value.saved)
            assertEquals(
                Duration.ofMinutes(40).toMillis(),
                profiles
                    .observe()
                    .first()
                    .goal
                    ?.durationMs,
            )
        }

    @Test
    fun `주간 빈도 키를 누르면 그 횟수로 바로 고른다`() =
        runTest {
            given()
            val vm = GoalSettingsViewModel(settings, clock)

            vm.selectWeeklyFrequency(5)

            assertEquals(5, vm.state.value.weeklyFrequency)
            assertTrue(vm.state.value.changed)
        }
}
