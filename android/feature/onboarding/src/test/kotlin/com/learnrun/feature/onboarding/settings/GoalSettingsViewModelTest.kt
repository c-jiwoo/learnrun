package com.learnrun.feature.onboarding.settings

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.GoalChangeField
import com.learnrun.core.domain.model.GoalChangeValue
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.stage.StageState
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
    fun `주간 빈도 예약을 취소하면 칸을 되돌리고 다른 항목을 저장해도 다시 예약하지 않는다`() =
        runTest {
            given(GoalChangeValue.WeeklyFrequency(3))
            val viewModel = GoalSettingsViewModel(settings, clock)
            assertEquals(3, viewModel.state.value.weeklyFrequency)

            viewModel.cancel(pendingId(GoalChangeField.WEEKLY_FREQUENCY))
            assertEquals(2, viewModel.state.value.weeklyFrequency)

            viewModel.selectAxis(Axis.DISTANCE)
            viewModel.submit()

            assertEquals(setOf(GoalChangeField.AXIS), pendingFields())
        }

    @Test
    fun `축 예약을 취소하면 목표 칸을 적용 중인 축으로 되돌리고 주간 빈도 예약은 남긴다`() =
        runTest {
            given(GoalChangeValue.AxisValue(Axis.DISTANCE), GoalChangeValue.WeeklyFrequency(4))
            val viewModel = GoalSettingsViewModel(settings, clock)
            assertEquals(Axis.DISTANCE, viewModel.state.value.goal.axis)

            viewModel.cancel(pendingId(GoalChangeField.AXIS))

            assertEquals(Axis.DURATION, viewModel.state.value.goal.axis)
            assertEquals("30", viewModel.state.value.goal.durationMinutes)
            assertEquals(4, viewModel.state.value.weeklyFrequency)

            viewModel.submit()

            assertEquals(setOf(GoalChangeField.WEEKLY_FREQUENCY), pendingFields())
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
