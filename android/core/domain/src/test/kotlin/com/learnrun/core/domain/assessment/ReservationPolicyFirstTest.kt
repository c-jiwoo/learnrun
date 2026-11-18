package com.learnrun.core.domain.assessment

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.ReservationBoundary
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.UUID

// T033·T093: 첫 측정 추천 기록 전이(research R9, data-model 3절). "시작"이면 APPLIED이고 choice는 기본값만 쓴다.
class ReservationPolicyFirstTest {
    private val userId = id(1)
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
        journeyKind = JourneyKind.EXTEND,
    )

    @Test
    fun `새 제안을 만들면 이전 대기 제안을 취소하고 새 제안을 더한다`() {
        val previous = awaiting(1)
        val proposal = awaiting(2)

        val rows = ReservationPolicy.onNewProposal(listOf(previous), proposal)

        assertEquals(listOf(previous.copy(status = LadderReservationStatus.CANCELLED), proposal), rows)
    }

    @Test
    fun `새 제안은 이미 적용되거나 취소된 추천 기록을 건드리지 않는다`() {
        val applied = awaiting(1).copy(status = LadderReservationStatus.APPLIED)
        val cancelled = awaiting(2).copy(status = LadderReservationStatus.CANCELLED)
        val proposal = awaiting(3)

        assertEquals(listOf(proposal), ReservationPolicy.onNewProposal(listOf(applied, cancelled), proposal))
    }

    @Test
    fun `시작은 대기 제안만 받는다`() {
        val waiting = awaiting(1)

        assertEquals(DomainResult.Success(waiting), ReservationPolicy.onStart(listOf(waiting), waiting.id))
        assertEquals(
            DomainResult.Failure(DomainError.Validation(ValidationCodes.INVALID_TRANSITION, "status")),
            ReservationPolicy.onStart(listOf(waiting.copy(status = LadderReservationStatus.APPLIED)), waiting.id),
        )
        assertEquals(
            DomainResult.Failure(DomainError.Conflict(ReservationPolicy.RESERVATION_NOT_FOUND)),
            ReservationPolicy.onStart(emptyList(), waiting.id),
        )
    }

    @Test
    fun `답하기 전 목표가 바뀌면 대기 제안을 취소한다`() {
        val waiting = awaiting(1)

        assertEquals(
            DomainResult.Success(waiting.copy(status = LadderReservationStatus.CANCELLED)),
            ReservationPolicy.onCancel(listOf(waiting), waiting.id),
        )
    }

    @Test
    fun `대기 중이 아닌 제안은 취소하지 않는다`() {
        val applied = awaiting(1).copy(status = LadderReservationStatus.APPLIED)

        assertEquals(
            DomainResult.Failure(DomainError.Validation(ValidationCodes.INVALID_TRANSITION, "status")),
            ReservationPolicy.onCancel(listOf(applied), applied.id),
        )
    }
}
