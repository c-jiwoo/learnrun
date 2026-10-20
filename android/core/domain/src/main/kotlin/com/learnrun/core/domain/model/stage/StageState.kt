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
) {
    fun validate(): DomainResult<StageState> =
        validated {
            check(axis != Axis.WEIGHT, "axis", ValidationCodes.NOT_ALLOWED)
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
