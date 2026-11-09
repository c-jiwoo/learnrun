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

/** 스테이지 상태(data-model 4절). 첫 유효 측정 전에는 없다. 004만 바꾼다. */
data class StageState(
    val userId: Id,
    val currentStageNumber: Int,
    val reachedAt: Instant,
    val axis: Axis,
    val maintenanceGoal: Goal,
    // 1.1.0부터 nullable. 최고 단계면 도전 목표가 없다(004 FR-010).
    val challengeGoal: Goal?,
    val targetPace: PaceRange,
    val ladderId: Id,
    val firstStageNumber: Int,
    val firstStageGoal: Goal,
    val assessmentId: Id,
    val weeklyCompletedRuns: Int,
    val belongingWeek: LocalDate,
    // 1.6.0 전 상태는 둘 다 null이다. 번호를 새 여정에 이어 붙이지 않는다.
    val journeyId: Id? = null,
    val journeyKind: JourneyKind? = null,
) {
    fun validate(): DomainResult<StageState> =
        validated {
            check(axis != Axis.WEIGHT, "axis", ValidationCodes.NOT_ALLOWED)
            check((journeyId == null) == (journeyKind == null), "journeyKind", ValidationCodes.MISMATCH)
            if (journeyId != null) {
                check(journeyKind?.accepts(axis) == true, "axis", ValidationCodes.MISMATCH)
                inRange(currentStageNumber, 1..Journey.MAX_STAGE_COUNT, "currentStageNumber")
                check(firstStageNumber == 1, "firstStageNumber", ValidationCodes.MISMATCH)
            }
            atLeast(currentStageNumber, 1, "currentStageNumber")
            atLeast(firstStageNumber, 1, "firstStageNumber")
            check(currentStageNumber >= firstStageNumber, "currentStageNumber", ValidationCodes.OUT_OF_RANGE)
            nested("maintenanceGoal", maintenanceGoal.validate())
            check(maintenanceGoal.axis == axis, "maintenanceGoal.axis", ValidationCodes.MISMATCH)
            challengeGoal?.let {
                nested("challengeGoal", it.validate())
                check(it.axis == axis, "challengeGoal.axis", ValidationCodes.MISMATCH)
            }
            nested("targetPace", targetPace.validate())
            nested("firstStageGoal", firstStageGoal.validate())
            check(firstStageGoal.axis == axis, "firstStageGoal.axis", ValidationCodes.MISMATCH)
            atLeast(weeklyCompletedRuns, 0, "weeklyCompletedRuns")
            check(RunCalendar.belongingWeekOf(belongingWeek) == belongingWeek, "belongingWeek", ValidationCodes.MISMATCH)
        }
}
