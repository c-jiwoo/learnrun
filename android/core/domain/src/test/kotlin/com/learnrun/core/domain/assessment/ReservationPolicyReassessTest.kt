package com.learnrun.core.domain.assessment

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.ReservationBoundary
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

/**
 * T047: 재측정 예약 전이(research R9·R10, US3 AS5~AS7, Edge "마지막 선택만 적용").
 * 적용 시 축·목표 불일치 취소는 004 판단이라 여기서 다루지 않는다.
 */
class ReservationPolicyReassessTest {
    private val userId = id(1)
    private val now = Instant.parse("2026-10-20T01:00:00Z")
    private val recommended = Goal(Axis.DURATION, durationMs = 960_000)
    private val currentGoal = Goal(Axis.DURATION, durationMs = 1_500_000)

    private fun id(n: Int) = Id(UUID.fromString("abababab-abab-4bab-8bab-%012d".format(n)))

    private fun awaiting(n: Int) =
        LadderReservation(
            id = id(100 + n),
            userId = userId,
            measurementId = id(200 + n),
            axis = Axis.DURATION,
            goal = null,
            recommendedFirstGoal = recommended,
            reason = "20분을 쉬지 않고 달렸으니 16분부터 시작해요",
            recommendedPace = PaceRange(405.0, 435.0),
            choice = null,
            selectedFirstGoal = null,
            selectedAt = null,
            boundary = ReservationBoundary.NEXT_STAGE_RUN,
            status = LadderReservationStatus.AWAITING_SELECTION,
            appliedLadderId = null,
            startStageNumber = null,
            appliedAt = null,
            appliedWeek = null,
        )

    private fun reserved(n: Int) =
        awaiting(n).copy(
            choice = LadderChoice.DEFAULT,
            selectedFirstGoal = recommended,
            selectedAt = now.minusSeconds(86_400),
            status = LadderReservationStatus.RESERVED,
        )

    private fun select(
        existing: List<LadderReservation>,
        reservation: LadderReservation,
        choice: LadderChoice,
        goal: Goal = recommended,
    ) = (ReservationPolicy.onNewSelection(existing, ReservationPolicy.Selection(reservation.id, choice, goal, now)) as DomainResult.Success)
        .value

    @Test
    fun `새로 짜기는 RESERVED가 되고 시작 단계 번호는 적용 때 정한다`() {
        val pending = awaiting(1)

        val rows = select(listOf(pending), pending, LadderChoice.EASIER, goal = Goal(Axis.DURATION, durationMs = 840_000))

        val selected = rows.single()
        assertEquals(LadderReservationStatus.RESERVED, selected.status)
        assertEquals(LadderChoice.EASIER, selected.choice)
        assertEquals(Goal(Axis.DURATION, durationMs = 840_000), selected.selectedFirstGoal)
        assertEquals(now, selected.selectedAt)
        assertNull(selected.startStageNumber)
        assertEquals(DomainResult.Success(selected), selected.validate())
    }

    @Test
    fun `다시 새로 짜기를 고르면 앞선 RESERVED를 취소하고 마지막 선택만 남긴다`() {
        val previous = reserved(1)
        val pending = awaiting(2)

        val rows = select(listOf(previous, pending), pending, LadderChoice.DEFAULT)

        assertEquals(
            listOf(LadderReservationStatus.RESERVED, LadderReservationStatus.CANCELLED),
            listOf(rows.first { it.id == pending.id }.status, rows.first { it.id == previous.id }.status),
        )
    }

    @Test
    fun `지금 스테이지 유지는 KEPT가 되고 지금 목표를 남기며 앞선 RESERVED를 취소한다`() {
        val previous = reserved(1)
        val pending = awaiting(2)

        val rows = select(listOf(previous, pending), pending, LadderChoice.KEEP, goal = currentGoal)

        val kept = rows.first { it.id == pending.id }
        assertEquals(LadderReservationStatus.KEPT, kept.status)
        assertEquals(currentGoal, kept.selectedFirstGoal)
        assertEquals(LadderReservationStatus.CANCELLED, rows.first { it.id == previous.id }.status)
    }

    @Test
    fun `새 유효 결과가 와도 고르기 전까지 기존 RESERVED는 그대로다`() {
        val previous = reserved(1)

        val rows = ReservationPolicy.onNewProposal(listOf(previous), awaiting(2))

        assertEquals(listOf(awaiting(2)), rows)
    }

    @Test
    fun `이미 적용되거나 취소된 RESERVED는 다시 취소하지 않는다`() {
        val applied = reserved(1).copy(status = LadderReservationStatus.CANCELLED)
        val pending = awaiting(2)

        val rows = select(listOf(applied, pending), pending, LadderChoice.DEFAULT)

        assertEquals(listOf(pending.id), rows.map { it.id })
    }
}
