package com.learnrun.core.domain.stage

import com.learnrun.core.domain.assessment.AssessmentPlanFactory
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.ReservationBoundary
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

/**
 * 003이 아직 부르는 `LadderReplacementRule.checkReservation`(FR-033) 계약만 남긴다(T131).
 * 조회·출발 준비의 여정 전환은 [JourneyTransitionRuleTest]가 검사한다.
 */
class LadderReplacementRuleTest {
    private val port: LadderReplacementRule = DefaultLadderReplacementRule()
    private val owner = Id(UUID(0, 1))
    private val durationProfile = profile(Axis.DURATION, Goal(Axis.DURATION, durationMs = 3_600_000))

    @Test
    fun `예약 당시 축과 목표가 같으면 유지하고 주간 빈도만 바뀌어도 유지한다`() {
        val pending = reservation(durationProfile)
        for (effective in listOf(durationProfile, durationProfile.copy(weeklyFrequency = 4))) {
            assertEquals(ReservationCheck.Keep, check(pending, effective))
        }
    }

    @Test
    fun `축이나 목표가 바뀌면 취소하고 체중 줄이기 축은 늘 취소한다`() {
        val pending = reservation(durationProfile)
        assertEquals(ReservationCheck.Cancel, check(pending, profile(Axis.DISTANCE, Goal(Axis.DISTANCE, distanceMeters = 5_000.0))))
        assertEquals(ReservationCheck.Cancel, check(pending, profile(Axis.DURATION, Goal(Axis.DURATION, durationMs = 4_200_000))))
        assertEquals(ReservationCheck.Cancel, port.checkReservation(pending, Axis.WEIGHT, null, null))
        val noGoal = reservation(profile(Axis.DURATION, null))
        assertEquals(ReservationCheck.Keep, port.checkReservation(noGoal, Axis.DURATION, null, null))
    }

    @Test
    fun `RECORD 목표 없음은 같은 거리만 정한 목표와 같다`() {
        val raw = profile(Axis.RECORD, null, 5_000.0)
        val normalized = raw.copy(goal = Goal(Axis.RECORD, distanceMeters = 5_000.0))
        val pending = reservation(raw, Goal(Axis.RECORD, distanceMeters = 5_000.0, targetTimeMs = 1_800_000))
        assertEquals(ReservationCheck.Keep, port.checkReservation(pending, Axis.RECORD, null, 5_000.0))
        for (effective in listOf(raw, normalized)) assertEquals(ReservationCheck.Keep, check(pending, effective))
        assertEquals(ReservationCheck.Cancel, port.checkReservation(pending, Axis.RECORD, null, 3_000.0))
    }

    private fun check(
        pending: LadderReservation,
        effective: UserProfile,
    ): ReservationCheck =
        port.checkReservation(
            pending,
            requireNotNull(effective.axis),
            AssessmentPlanFactory.goalOf(effective),
            effective.targetDistanceMeters,
        )

    private fun profile(
        axis: Axis,
        goal: Goal?,
        distance: Double? = null,
    ): UserProfile = UserProfile.initial(owner).copy(axis = axis, goal = goal, targetDistanceMeters = distance, weeklyFrequency = 3)

    private fun reservation(
        effective: UserProfile,
        first: Goal = Goal(Axis.DURATION, durationMs = 1_050_000),
    ): LadderReservation =
        LadderReservation(
            Id(UUID(0, 20)),
            owner,
            Id(UUID(0, 4)),
            requireNotNull(effective.axis),
            AssessmentPlanFactory.goalOf(effective),
            first,
            "재측정 선택",
            PaceRange(345.0, 375.0),
            LadderChoice.DEFAULT,
            first,
            Instant.parse("2026-10-21T23:58:20Z"),
            ReservationBoundary.NEXT_STAGE_RUN,
            LadderReservationStatus.RESERVED,
            null,
            null,
            null,
            null,
        )
}
