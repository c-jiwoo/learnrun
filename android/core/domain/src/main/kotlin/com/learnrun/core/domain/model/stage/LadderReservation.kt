package com.learnrun.core.domain.model.stage

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validated
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.RunCalendar
import java.time.Instant
import java.time.LocalDate

enum class LadderChoice {
    DEFAULT,
    EASIER,
    KEEP,
}

enum class ReservationBoundary {
    INITIAL_SELECTION,
    NEXT_STAGE_RUN,
}

enum class LadderReservationStatus {
    AWAITING_SELECTION,
    RESERVED,
    APPLIED,
    CANCELLED,
    KEPT,
    ;

    /** data-model 10절 상태 전이. 첫 측정은 선택 확정과 함께 바로 APPLIED다. */
    fun canMoveTo(next: LadderReservationStatus): Boolean =
        when (this) {
            AWAITING_SELECTION -> next in setOf(RESERVED, APPLIED, KEPT, CANCELLED)
            RESERVED -> next in setOf(APPLIED, CANCELLED)
            APPLIED, CANCELLED, KEPT -> false
        }
}

/** 사다리 추천·교체 예약(data-model 10절). 축·목표 변경 예약은 여기서 표현하지 않는다. */
data class LadderReservation(
    val id: Id,
    val userId: Id,
    val measurementId: Id,
    val axis: Axis,
    val goal: Goal?,
    val recommendedFirstGoal: Goal,
    val reason: String,
    val recommendedPace: PaceRange,
    val choice: LadderChoice?,
    val selectedFirstGoal: Goal?,
    val selectedAt: Instant?,
    val boundary: ReservationBoundary,
    val status: LadderReservationStatus,
    val appliedLadderId: Id?,
    val startStageNumber: Int?,
    val appliedAt: Instant?,
    val appliedWeek: LocalDate?,
) {
    fun validate(): DomainResult<LadderReservation> =
        validated {
            check(axis != Axis.WEIGHT, "axis", ValidationCodes.NOT_ALLOWED)
            goal?.let {
                nested("goal", it.validate())
                check(it.axis == axis, "goal.axis", ValidationCodes.MISMATCH)
            }
            nested("recommendedFirstGoal", recommendedFirstGoal.validate())
            check(recommendedFirstGoal.axis == axis, "recommendedFirstGoal.axis", ValidationCodes.MISMATCH)
            nested("recommendedPace", recommendedPace.validate())
            selectedFirstGoal?.let {
                nested("selectedFirstGoal", it.validate())
                check(it.axis != Axis.WEIGHT, "selectedFirstGoal.axis", ValidationCodes.NOT_ALLOWED)
                // KEEP은 추천 축과 무관하게 현재 스테이지의 목표를 복사한다.
                if (choice != LadderChoice.KEEP) check(it.axis == axis, "selectedFirstGoal.axis", ValidationCodes.MISMATCH)
            }
            atLeast(startStageNumber, 1, "startStageNumber")
            // KEEP은 재측정만 가능하다.
            if (choice == LadderChoice.KEEP) check(boundary == ReservationBoundary.NEXT_STAGE_RUN, "choice", ValidationCodes.NOT_ALLOWED)
            if (choice != null) {
                required(selectedAt, "selectedAt")
                required(selectedFirstGoal, "selectedFirstGoal")
            }
            when (status) {
                LadderReservationStatus.AWAITING_SELECTION -> {
                    absent(choice, "choice")
                }

                LadderReservationStatus.RESERVED -> {
                    required(choice, "choice")
                    check(boundary == ReservationBoundary.NEXT_STAGE_RUN, "boundary", ValidationCodes.MISMATCH)
                }

                LadderReservationStatus.APPLIED -> {
                    required(choice, "choice")
                    required(appliedLadderId, "appliedLadderId")
                    required(startStageNumber, "startStageNumber")
                    required(appliedAt, "appliedAt")
                    required(appliedWeek, "appliedWeek")
                }

                LadderReservationStatus.KEPT -> {
                    check(choice == LadderChoice.KEEP, "choice", ValidationCodes.MISMATCH)
                }

                LadderReservationStatus.CANCELLED -> {
                    Unit
                }
            }
            appliedWeek?.let { check(RunCalendar.belongingWeekOf(it) == it, "appliedWeek", ValidationCodes.MISMATCH) }
        }
}
