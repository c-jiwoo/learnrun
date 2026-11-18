package com.learnrun.core.domain.assessment

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus

/**
 * 추천 기록 전이(research R9, data-model 3절). 순수 함수이고 저장은 [AssessmentRepository]가 한다.
 * 2026-11-06부터 "시작" 하나라 `LadderChoice`는 기본값만 쓰고, 교체 예약(RESERVED)과 유지(KEPT)는 만들지 않는다.
 *
 * - 새 유효 측정 제안: 앞선 AWAITING_SELECTION을 CANCELLED로 닫는다. 사용자당 대기 제안은 하나다.
 * - "시작": AWAITING_SELECTION만 받는다. APPLIED와 StageState·여정 생성은 001 selectLadder가 한 트랜잭션에서 한다.
 * - 답하기 전 목표가 바뀌었거나 "지금 여정 계속": AWAITING_SELECTION → CANCELLED.
 */
object ReservationPolicy {
    const val RESERVATION_NOT_FOUND = "RESERVATION_NOT_FOUND"

    fun onNewProposal(
        existing: List<LadderReservation>,
        proposal: LadderReservation,
    ): List<LadderReservation> =
        existing
            .filter { it.id != proposal.id && it.status == LadderReservationStatus.AWAITING_SELECTION }
            .map { it.copy(status = LadderReservationStatus.CANCELLED) } + proposal

    /** "시작"할 대기 제안. 없거나 이미 답한 제안이면 실패다. */
    fun onStart(
        existing: List<LadderReservation>,
        reservationId: Id,
    ): DomainResult<LadderReservation> = awaiting(existing, reservationId)

    /** 답하기 전 목표가 바뀌었거나 "지금 여정 계속"을 골라 대기 제안을 닫는다. 같은 측정값으로 새 제안을 만드는 일은 저장소가 한다. */
    fun onCancel(
        existing: List<LadderReservation>,
        reservationId: Id,
    ): DomainResult<LadderReservation> =
        when (val found = awaiting(existing, reservationId)) {
            is DomainResult.Success -> DomainResult.Success(found.value.copy(status = LadderReservationStatus.CANCELLED))
            is DomainResult.Failure -> found
        }

    private fun awaiting(
        existing: List<LadderReservation>,
        reservationId: Id,
    ): DomainResult<LadderReservation> {
        val reservation =
            existing.firstOrNull { it.id == reservationId }
                ?: return DomainResult.Failure(DomainError.Conflict(RESERVATION_NOT_FOUND))
        if (reservation.status != LadderReservationStatus.AWAITING_SELECTION) {
            return validationFailure(ValidationCodes.INVALID_TRANSITION, "status")
        }
        return DomainResult.Success(reservation)
    }
}
