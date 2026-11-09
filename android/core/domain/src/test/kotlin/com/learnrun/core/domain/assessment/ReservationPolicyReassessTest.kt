package com.learnrun.core.domain.assessment

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.ReservationBoundary
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

// T047·T106: 재측정 새 여정 제안 전이(research R9, data-model 3절). 1.6.0부터 재측정 제안도 확인 즉시 적용(INITIAL_SELECTION)이고
// "새 여정 시작"은 APPLIED, "지금 여정 계속"은 CANCELLED다. 교체 예약(RESERVED)과 유지(KEPT)는 만들지 않는다.
// 수준이 1단계 이상이면 추천 기록을 만들지 않는 일은 저장소(T107)가 확인한다.
class ReservationPolicyReassessTest {
    private val userId = id(1)

    private fun id(n: Int) = Id(UUID.fromString("abababab-abab-4bab-8bab-%012d".format(n)))

    private fun awaiting(n: Int) =
        LadderReservation(
            id = id(100 + n),
            userId = userId,
            measurementId = id(200 + n),
            axis = Axis.DURATION,
            goal = Goal(Axis.DURATION, durationMs = 1_800_000),
            recommendedFirstGoal = Goal(Axis.DURATION, durationMs = 540_000),
            reason = "10분을 쉬지 않고 달렸으니 9분부터 늘려 가요",
            recommendedPace = PaceRange(530.0, 560.0),
            choice = null,
            selectedFirstGoal = null,
            selectedAt = null,
            boundary = ReservationBoundary.INITIAL_SELECTION,
            status = LadderReservationStatus.AWAITING_SELECTION,
            appliedLadderId = null,
            startStageNumber = null,
            appliedAt = null,
            appliedWeek = null,
            journeyKind = JourneyKind.HOLD,
        )

    @Test
    fun `새 유효 재측정 제안이 오면 앞선 대기 제안을 취소한다`() {
        val previous = awaiting(1)
        val proposal = awaiting(2)

        val rows = ReservationPolicy.onNewProposal(listOf(previous), proposal)

        assertEquals(listOf(previous.copy(status = LadderReservationStatus.CANCELLED), proposal), rows)
    }

    @Test
    fun `새 여정 시작은 대기 제안만 받는다`() {
        val waiting = awaiting(1)

        assertEquals(DomainResult.Success(waiting), ReservationPolicy.onStart(listOf(waiting), waiting.id))
    }

    @Test
    fun `지금 여정 계속은 대기 제안을 CANCELLED로 닫는다`() {
        val waiting = awaiting(1)

        assertEquals(
            DomainResult.Success(waiting.copy(status = LadderReservationStatus.CANCELLED)),
            ReservationPolicy.onCancel(listOf(waiting), waiting.id),
        )
    }

    @Test
    fun `어떤 전이도 RESERVED나 KEPT를 만들지 않는다`() {
        val waiting = awaiting(1)
        val rows =
            ReservationPolicy.onNewProposal(listOf(waiting), awaiting(2)) +
                listOfNotNull((ReservationPolicy.onCancel(listOf(waiting), waiting.id) as DomainResult.Success).value)

        assertTrue(
            rows.none { it.status == LadderReservationStatus.RESERVED || it.status == LadderReservationStatus.KEPT },
        )
    }
}
