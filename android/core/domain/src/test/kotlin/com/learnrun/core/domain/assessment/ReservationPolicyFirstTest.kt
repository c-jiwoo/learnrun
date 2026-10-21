package com.learnrun.core.domain.assessment

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.stage.LadderReplacementRule
import com.learnrun.core.domain.stage.ReservationCheck
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

// T033: 첫 측정 예약 전이(research R9, data-model 3절)
class ReservationPolicyFirstTest {
    private val userId = id(1)
    private val now = Instant.parse("2026-10-13T01:00:00Z")
    private val durationGoal = Goal(Axis.DURATION, durationMs = 1_800_000)

    private fun id(n: Int) = Id(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-%012d".format(n)))

    private fun awaiting(
        n: Int,
        measurement: Int = n,
        boundary: ReservationBoundary = ReservationBoundary.INITIAL_SELECTION,
        axis: Axis = Axis.DURATION,
        goal: Goal? = durationGoal,
    ) = LadderReservation(
        id = id(100 + n),
        userId = userId,
        measurementId = id(200 + measurement),
        axis = axis,
        goal = goal,
        recommendedFirstGoal = Goal(Axis.DURATION, durationMs = 960_000),
        reason = "20분을 쉬지 않고 달렸으니 16분부터 시작해요",
        recommendedPace = PaceRange(405.0, 435.0),
        choice = null,
        selectedFirstGoal = null,
        selectedAt = null,
        boundary = boundary,
        status = LadderReservationStatus.AWAITING_SELECTION,
        appliedLadderId = null,
        startStageNumber = null,
        appliedAt = null,
        appliedWeek = null,
    )

    @Test
    fun `새 제안을 만들면 이전 대기 제안을 취소하고 새 제안을 더한다`() {
        val old = awaiting(1)
        val proposal = awaiting(2)

        val rows = ReservationPolicy.onNewProposal(listOf(old), proposal)

        assertEquals(listOf(old.copy(status = LadderReservationStatus.CANCELLED), proposal), rows)
    }

    @Test
    fun `새 제안은 이미 고른 RESERVED 예약을 건드리지 않는다`() {
        val reserved =
            awaiting(1, boundary = ReservationBoundary.NEXT_STAGE_RUN).copy(
                status = LadderReservationStatus.RESERVED,
                choice = LadderChoice.DEFAULT,
                selectedFirstGoal = Goal(Axis.DURATION, durationMs = 960_000),
                selectedAt = now,
            )
        val proposal = awaiting(2, boundary = ReservationBoundary.NEXT_STAGE_RUN)

        assertEquals(listOf(proposal), ReservationPolicy.onNewProposal(listOf(reserved), proposal))
    }

    @Test
    fun `첫 측정 선택은 대기 제안에서 기본이나 조금 쉽게만 고를 수 있다`() {
        val pending = awaiting(1)

        LadderChoice.entries.filter { it != LadderChoice.KEEP }.forEach { choice ->
            val result = ReservationPolicy.onNewSelection(listOf(pending), selection(pending, choice))
            // 첫 측정 적용(APPLIED·첫 StageState)은 001 selectLadder가 한 트랜잭션에서 한다.
            assertEquals(DomainResult.Success(emptyList<LadderReservation>()), result, "$choice")
        }
        assertEquals(
            DomainResult.Failure(DomainError.Validation(ValidationCodes.NOT_ALLOWED, "choice")),
            ReservationPolicy.onNewSelection(listOf(pending), selection(pending, LadderChoice.KEEP)),
        )
    }

    @Test
    fun `대기 중이 아닌 제안은 고를 수 없다`() {
        val cancelled = awaiting(1).copy(status = LadderReservationStatus.CANCELLED)

        assertEquals(
            DomainResult.Failure(DomainError.Validation(ValidationCodes.INVALID_TRANSITION, "status")),
            ReservationPolicy.onNewSelection(listOf(cancelled), selection(cancelled, LadderChoice.DEFAULT)),
        )
        assertEquals(
            DomainResult.Failure(DomainError.Conflict(ReservationPolicy.RESERVATION_NOT_FOUND)),
            ReservationPolicy.onNewSelection(emptyList(), selection(cancelled, LadderChoice.DEFAULT)),
        )
    }

    @Test
    fun `선택 전 축·목표가 바뀌어 004가 Cancel이면 대기 제안을 취소하고 같은 측정값으로 새 제안을 만든다`() {
        val pending = awaiting(1)
        val changedGoal = Goal(Axis.DISTANCE, distanceMeters = 5_000.0)
        val rule = rule { reservation, axis, goal -> if (reservation.axis == axis && reservation.goal == goal) Keep else Cancel }

        val check = rule.checkReservation(pending, Axis.DISTANCE, changedGoal, null)
        val cancelled = ReservationPolicy.onProposalOutdated(listOf(pending), pending.id)
        val renewed = awaiting(2, measurement = 1, axis = Axis.DISTANCE, goal = changedGoal)
        val rows = ReservationPolicy.onNewProposal(listOf((cancelled as DomainResult.Success).value), renewed)

        assertEquals(ReservationCheck.Cancel, check)
        assertEquals(pending.copy(status = LadderReservationStatus.CANCELLED), cancelled.value)
        assertEquals(listOf(renewed), rows)
        assertEquals(pending.measurementId, renewed.measurementId)
    }

    @Test
    fun `주간 빈도만 바뀌어 004가 Keep이면 제안을 그대로 둔다`() {
        val pending = awaiting(1)
        val rule = rule { reservation, axis, goal -> if (reservation.axis == axis && reservation.goal == goal) Keep else Cancel }

        assertEquals(ReservationCheck.Keep, rule.checkReservation(pending, Axis.DURATION, durationGoal, null))
    }

    @Test
    fun `대기 중이 아닌 제안은 낡았다고 취소하지 않는다`() {
        val kept = awaiting(1).copy(status = LadderReservationStatus.CANCELLED)

        assertEquals(
            DomainResult.Failure(DomainError.Validation(ValidationCodes.INVALID_TRANSITION, "status")),
            ReservationPolicy.onProposalOutdated(listOf(kept), kept.id),
        )
    }

    private fun selection(
        reservation: LadderReservation,
        choice: LadderChoice,
    ) = ReservationPolicy.Selection(reservation.id, choice, reservation.recommendedFirstGoal, now)

    private fun rule(check: (LadderReservation, Axis, Goal?) -> ReservationCheck) =
        LadderReplacementRule { reservation, axis, goal, _ -> check(reservation, axis, goal) }

    private companion object {
        val Keep = ReservationCheck.Keep
        val Cancel = ReservationCheck.Cancel
    }
}
