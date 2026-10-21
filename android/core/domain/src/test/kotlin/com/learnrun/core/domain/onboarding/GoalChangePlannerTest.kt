package com.learnrun.core.domain.onboarding

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.GoalChangeValue
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.GoalChangeInput
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.onboarding.OnboardingFixtures
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** research R5~R7. 고정 시각은 서울 2026-10-21(수) 10:00이다. */
class GoalChangePlannerTest {
    private val seoul = ZoneId.of("Asia/Seoul")
    private val wednesday = Instant.parse("2026-10-21T01:00:00Z")
    private val nextMonday = LocalDate.of(2026, 10, 26)
    private val clock = FixedClock(wednesday, seoul)

    private val thirtyMinutes = Duration.ofMinutes(30).toMillis()
    private val durationGoal = Goal(Axis.DURATION, durationMs = thirtyMinutes)

    // DURATION 30분·주 2회로 스테이지를 시작한 사용자.
    private val profile: UserProfile =
        OnboardingFixtures.withGoal(UserProfile.initial(OnboardingFixtures.USER_ID), Axis.DURATION).copy(weeklyFrequency = 2)

    private val stage =
        StageState(
            userId = OnboardingFixtures.USER_ID,
            currentStageNumber = 3,
            reachedAt = wednesday.minus(Duration.ofDays(3)),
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

    private val unchanged = GoalEdit(Axis.DURATION, GoalInput(durationMs = thirtyMinutes), weeklyFrequency = 2)

    private fun id(n: Int) = Id(UUID.fromString("00000000-0000-4000-8000-%012d".format(n)))

    private fun pending(
        id: Id,
        previous: GoalChangeValue,
        next: GoalChangeValue,
    ) = GoalChangeReservation.create(id, OnboardingFixtures.USER_ID, previous, next, wednesday.minus(Duration.ofDays(1)), seoul)

    private fun plan(
        edit: GoalEdit,
        stage: StageState? = this.stage,
        pending: List<GoalChangeReservation> = emptyList(),
        clock: FixedClock = this.clock,
    ) = GoalChangePlanner.plan(profile, stage, pending, edit, clock)

    private val rejected = GoalChangePlan.Rejected(GoalViolation(GoalChangePlanner.GOAL_REQUIRED_WITH_STAGE, "goal"))

    private fun reserve(
        vararg changes: GoalChangeValue,
        cancelIds: List<Id> = emptyList(),
        effectiveOn: LocalDate = nextMonday,
    ) = GoalChangePlan.Reserve(changes.map { GoalChangeInput(it) }, cancelIds, effectiveOn)

    @Nested
    inner class BeforeStage {
        @Test
        fun `스테이지가 없으면 축·목표·주간 빈도를 바로 바꾼다`() {
            val edit = GoalEdit(Axis.RECORD, GoalInput(distanceMeters = 5_000.0), weeklyFrequency = 3)

            val result = plan(edit, stage = null)

            assertEquals(
                GoalChangePlan.ImmediatePatch(
                    ProfilePatch(
                        axis = Patch.Set(Axis.RECORD),
                        targetDistanceMeters = Patch.Set(5_000.0),
                        goal = Patch.Set(Goal(Axis.RECORD, distanceMeters = 5_000.0)),
                        weeklyFrequency = Patch.Set(3),
                    ),
                ),
                result,
            )
        }
    }

    @Nested
    inner class WithStage {
        @Test
        fun `축을 바꾸면 AXIS와 새 축의 GOAL을 같은 effectiveOn으로 예약한다`() {
            val edit = GoalEdit(Axis.DISTANCE, GoalInput(distanceMeters = 5_000.0), weeklyFrequency = 2)

            assertEquals(
                reserve(GoalChangeValue.AxisValue(Axis.DISTANCE), GoalChangeValue.GoalValue(Goal(Axis.DISTANCE, distanceMeters = 5_000.0))),
                plan(edit),
            )
        }

        @Test
        fun `새 축의 목표 값을 비우면 AXIS만 예약하지 않고 거절한다`() {
            assertEquals(rejected, plan(GoalEdit(Axis.DISTANCE, GoalInput(), weeklyFrequency = 2)))
        }

        @Test
        fun `같은 축에서 있던 목표 값을 비우면 거절한다`() {
            assertEquals(rejected, plan(unchanged.copy(goal = GoalInput())))
        }

        @Test
        fun `적용 중인 목표도 비어 있으면 비운 채 다른 항목을 바꿀 수 있다`() {
            val withoutGoal = profile.copy(goal = null)

            val result =
                GoalChangePlanner.plan(
                    withoutGoal,
                    stage,
                    emptyList(),
                    unchanged.copy(goal = GoalInput(), weeklyFrequency = 4),
                    clock,
                )

            assertEquals(reserve(GoalChangeValue.WeeklyFrequency(4)), result)
        }

        @Test
        fun `목표 값만 바꾸면 GOAL만 예약한다`() {
            val fortyMinutes = Duration.ofMinutes(40).toMillis()

            assertEquals(
                reserve(GoalChangeValue.GoalValue(Goal(Axis.DURATION, durationMs = fortyMinutes))),
                plan(unchanged.copy(goal = GoalInput(durationMs = fortyMinutes))),
            )
        }

        @Test
        fun `RECORD로 바꾸며 목표 기록을 비우면 목표 거리만 담은 GOAL을 예약한다`() {
            val edit = GoalEdit(Axis.RECORD, GoalInput(distanceMeters = 10_000.0), weeklyFrequency = 2)

            assertEquals(
                reserve(
                    GoalChangeValue.AxisValue(Axis.RECORD),
                    GoalChangeValue.GoalValue(Goal(Axis.RECORD, distanceMeters = 10_000.0, targetTimeMs = null)),
                ),
                plan(edit),
            )
        }

        @Test
        fun `주간 빈도만 바꾸면 WEEKLY_FREQUENCY만 예약한다`() {
            assertEquals(reserve(GoalChangeValue.WeeklyFrequency(4)), plan(unchanged.copy(weeklyFrequency = 4)))
        }

        @Test
        fun `바뀐 것이 없으면 예약하지 않는다`() {
            assertEquals(reserve(), plan(unchanged))
        }

        @Test
        fun `대기 중인 같은 항목을 다시 바꾸면 이전 예약을 취소하고 새로 예약한다`() {
            val waiting = pending(id(10), GoalChangeValue.WeeklyFrequency(2), GoalChangeValue.WeeklyFrequency(3))

            val result = plan(unchanged.copy(weeklyFrequency = 4), pending = listOf(waiting))

            assertEquals(reserve(GoalChangeValue.WeeklyFrequency(4), cancelIds = listOf(id(10))), result)
        }

        @Test
        fun `대기 예약과 같은 값으로 다시 저장하면 그대로 둔다`() {
            val waiting = pending(id(10), GoalChangeValue.WeeklyFrequency(2), GoalChangeValue.WeeklyFrequency(3))

            assertEquals(reserve(), plan(unchanged.copy(weeklyFrequency = 3), pending = listOf(waiting)))
        }

        @Test
        fun `현재 적용 중인 값으로 되돌리면 새 예약 없이 대기 예약만 취소한다`() {
            val waitingAxis = pending(id(11), GoalChangeValue.AxisValue(Axis.DURATION), GoalChangeValue.AxisValue(Axis.DISTANCE))
            val waitingGoal =
                pending(
                    id(12),
                    GoalChangeValue.GoalValue(durationGoal),
                    GoalChangeValue.GoalValue(Goal(Axis.DISTANCE, distanceMeters = 5_000.0)),
                )

            assertEquals(reserve(cancelIds = listOf(id(11), id(12))), plan(unchanged, pending = listOf(waitingAxis, waitingGoal)))
        }
    }

    @Nested
    inner class EffectiveOn {
        @Test
        fun `월요일에 바꿔도 다음 월요일부터 적용한다`() {
            val monday = FixedClock(Instant.parse("2026-10-26T01:00:00Z"), seoul)

            val result = plan(unchanged.copy(weeklyFrequency = 3), clock = monday)

            assertEquals(LocalDate.of(2026, 11, 2), (result as GoalChangePlan.Reserve).effectiveOn)
        }

        @Test
        fun `변경 시점 기기 시간대의 날짜로 다음 월요일을 정한다`() {
            // 같은 순간이 서울은 10-26(월) 15:30, LA는 10-25(일) 23:30이다.
            val at = Instant.parse("2026-10-26T06:30:00Z")
            val inSeoul = plan(unchanged.copy(weeklyFrequency = 3), clock = FixedClock(at, seoul))
            val inLa = plan(unchanged.copy(weeklyFrequency = 3), clock = FixedClock(at, ZoneId.of("America/Los_Angeles")))

            assertEquals(LocalDate.of(2026, 11, 2), (inSeoul as GoalChangePlan.Reserve).effectiveOn)
            assertEquals(LocalDate.of(2026, 10, 26), (inLa as GoalChangePlan.Reserve).effectiveOn)
        }
    }

    @Nested
    inner class CancelGroup {
        private val axis = pending(id(20), GoalChangeValue.AxisValue(Axis.DURATION), GoalChangeValue.AxisValue(Axis.DISTANCE))
        private val goal =
            pending(
                id(21),
                GoalChangeValue.GoalValue(durationGoal),
                GoalChangeValue.GoalValue(Goal(Axis.DISTANCE, distanceMeters = 5_000.0)),
            )
        private val frequency = pending(id(22), GoalChangeValue.WeeklyFrequency(2), GoalChangeValue.WeeklyFrequency(3))

        @Test
        fun `축 예약을 취소하면 새 축의 목표 예약도 함께 취소한다`() {
            assertEquals(listOf(id(20), id(21)), GoalChangePlanner.cancelGroup(profile, listOf(axis, goal, frequency), id(20)))
        }

        @Test
        fun `새 축의 목표 예약을 취소하면 축 예약도 함께 취소한다`() {
            assertEquals(listOf(id(20), id(21)), GoalChangePlanner.cancelGroup(profile, listOf(axis, goal, frequency), id(21)))
        }

        @Test
        fun `같은 축의 목표 예약이나 주간 빈도 예약은 그것만 취소한다`() {
            val sameAxisGoal =
                pending(
                    id(23),
                    GoalChangeValue.GoalValue(durationGoal),
                    GoalChangeValue.GoalValue(Goal(Axis.DURATION, durationMs = Duration.ofMinutes(40).toMillis())),
                )

            assertEquals(listOf(id(23)), GoalChangePlanner.cancelGroup(profile, listOf(sameAxisGoal, frequency), id(23)))
            assertEquals(listOf(id(22)), GoalChangePlanner.cancelGroup(profile, listOf(axis, goal, frequency), id(22)))
        }
    }
}
