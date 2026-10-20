package com.learnrun.core.domain.assessment

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.ReservationBoundary
import java.time.Instant

/**
 * 사다리 추천·교체 예약 전이(research R9, data-model 3절). 순수 함수이고 저장은 [AssessmentRepository]가 한다.
 * 결과는 저장할 행 목록이다. 적용 시 축·목표 불일치 취소(004 FR-033)는 004가 판단하므로 여기서 다루지 않는다.
 */
object ReservationPolicy {
    const val RESERVATION_NOT_FOUND = "RESERVATION_NOT_FOUND"

    /** 사용자가 고른 시작 강도·교체. [selectedFirstGoal]은 DEFAULT면 추천 목표, EASIER면 한 칸 더 쉬운 목표다. */
    data class Selection(
        val reservationId: Id,
        val choice: LadderChoice,
        val selectedFirstGoal: Goal,
        val selectedAt: Instant,
    )

    /** 새 유효 측정 제안. 이전 AWAITING_SELECTION은 CANCELLED로 바꾸고 RESERVED는 그대로 둔다. 사용자당 대기 제안은 하나다. */
    fun onNewProposal(
        existing: List<LadderReservation>,
        proposal: LadderReservation,
    ): List<LadderReservation> =
        existing
            .filter { it.id != proposal.id && it.status == LadderReservationStatus.AWAITING_SELECTION }
            .map { it.copy(status = LadderReservationStatus.CANCELLED) } + proposal

    /**
     * 선택. 첫 측정(INITIAL_SELECTION)은 검증만 하고 빈 목록을 돌려준다. APPLIED와 첫 StageState는 001 selectLadder가 한 트랜잭션에서 만든다.
     * 첫 측정에서는 "지금 스테이지 유지"를 고를 수 없다.
     */
    fun onNewSelection(
        existing: List<LadderReservation>,
        selection: Selection,
    ): DomainResult<List<LadderReservation>> {
        val reservation =
            existing.firstOrNull { it.id == selection.reservationId }
                ?: return DomainResult.Failure(DomainError.Conflict(RESERVATION_NOT_FOUND))
        if (reservation.status != LadderReservationStatus.AWAITING_SELECTION) {
            return validationFailure(ValidationCodes.INVALID_TRANSITION, "status")
        }
        return when (reservation.boundary) {
            ReservationBoundary.INITIAL_SELECTION -> {
                if (selection.choice == LadderChoice.KEEP) {
                    validationFailure(ValidationCodes.NOT_ALLOWED, "choice")
                } else {
                    DomainResult.Success(emptyList())
                }
            }

            ReservationBoundary.NEXT_STAGE_RUN -> {
                validationFailure(ValidationCodes.NOT_ALLOWED, "boundary")
            }
        }
    }

    /** 선택 전에 지금 적용 중인 축·목표가 바뀌어 004 checkReservation이 Cancel이면 대기 제안을 취소한다. 같은 측정값으로 새 제안을 만드는 일은 저장소가 한다. */
    fun onProposalOutdated(
        existing: List<LadderReservation>,
        reservationId: Id,
    ): DomainResult<LadderReservation> {
        val reservation =
            existing.firstOrNull { it.id == reservationId }
                ?: return DomainResult.Failure(DomainError.Conflict(RESERVATION_NOT_FOUND))
        if (reservation.status != LadderReservationStatus.AWAITING_SELECTION) {
            return validationFailure(ValidationCodes.INVALID_TRANSITION, "status")
        }
        return DomainResult.Success(reservation.copy(status = LadderReservationStatus.CANCELLED))
    }
}
