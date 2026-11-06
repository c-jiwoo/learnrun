package com.learnrun.core.domain.model.stage

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validated
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunCalendar
import java.time.Instant
import java.time.LocalDate

enum class LadderReplacementReason {
    REASSESSMENT,
    GOAL_CHANGE,
    NEXT_JOURNEY,
}

/** 사다리 교체 이력(data-model 11절). append-only. 첫 사다리 생성은 이력이 아니다. */
data class LadderReplacementHistory(
    val id: Id,
    val userId: Id,
    val previousLadderId: Id,
    val newLadderId: Id,
    val reason: LadderReplacementReason,
    val referenceRunId: Id?,
    val goalChangeReservationId: Id?,
    val selectedAt: Instant,
    val appliedAt: Instant,
    val appliedWeek: LocalDate,
    val previousLastStageNumber: Int,
    val newStartStageNumber: Int,
    val newAxis: Axis,
    val newGoal: Goal,
    val profileChangeId: Id? = null,
    val previousJourneyId: Id? = null,
    val newJourneyId: Id? = null,
    val newJourneyKind: JourneyKind? = null,
    val referenceMeasurementId: Id? = null,
) {
    fun validate(): DomainResult<LadderReplacementHistory> =
        validated {
            check(newAxis != Axis.WEIGHT, "newAxis", ValidationCodes.NOT_ALLOWED)
            when (reason) {
                LadderReplacementReason.REASSESSMENT -> {
                    required(referenceRunId, "referenceRunId")
                    absent(profileChangeId, "profileChangeId")
                }

                LadderReplacementReason.NEXT_JOURNEY -> {
                    required(referenceRunId, "referenceRunId")
                    required(previousJourneyId, "previousJourneyId")
                    required(newJourneyId, "newJourneyId")
                    required(newJourneyKind, "newJourneyKind")
                }

                LadderReplacementReason.GOAL_CHANGE -> {
                    check((goalChangeReservationId == null) != (profileChangeId == null), "profileChangeId", ValidationCodes.MISMATCH)
                    if (profileChangeId != null) required(referenceRunId, "referenceRunId")
                }
            }
            atLeast(previousLastStageNumber, 1, "previousLastStageNumber")
            check(newStartStageNumber == previousLastStageNumber + 1, "newStartStageNumber", ValidationCodes.MISMATCH)
            nested("newGoal", newGoal.validate())
            check(newGoal.axis == newAxis, "newGoal.axis", ValidationCodes.MISMATCH)
            notBefore(selectedAt, appliedAt, "appliedAt")
            check(RunCalendar.belongingWeekOf(appliedWeek) == appliedWeek, "appliedWeek", ValidationCodes.MISMATCH)
        }
}
