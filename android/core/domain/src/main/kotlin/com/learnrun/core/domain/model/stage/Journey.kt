package com.learnrun.core.domain.model.stage

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validated
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import java.time.Instant

enum class JourneyKind {
    EXTEND,
    REDUCE,
    HOLD,
    ;

    fun accepts(axis: Axis): Boolean =
        when (this) {
            EXTEND -> axis == Axis.DURATION
            REDUCE -> axis == Axis.DISTANCE
            HOLD -> axis == Axis.DURATION || axis == Axis.DISTANCE
        }
}

enum class JourneyStartBasis {
    MEASUREMENT,
    PREVIOUS_JOURNEY,
    GOAL_CHANGE,
}

enum class JourneyEndReason {
    NEXT_JOURNEY,
    GOAL_CHANGE,
    REASSESSMENT,
}

/** 공통 계약 1.6.0의 여정(data-model 4-1절). 생성·종료 규칙과 사다리 계산은 004가 맡는다. */
data class Journey(
    val id: Id,
    val userId: Id,
    val kind: JourneyKind,
    val axis: Axis,
    val fixedGoal: Goal,
    val finalGoal: Goal,
    val ladderId: Id,
    val stageCount: Int,
    val startBasis: JourneyStartBasis,
    val startBasisId: Id?,
    val startedAt: Instant,
    val endedAt: Instant?,
    val endReason: JourneyEndReason?,
) {
    fun validate(): DomainResult<Journey> =
        validated {
            check(kind.accepts(axis), "axis", ValidationCodes.MISMATCH)
            nested("fixedGoal", fixedGoal.validate())
            nested("finalGoal", finalGoal.validate())
            check(fixedGoal.axis == axis, "fixedGoal.axis", ValidationCodes.MISMATCH)
            check(finalGoal.axis == axis, "finalGoal.axis", ValidationCodes.MISMATCH)
            if (axis == Axis.DURATION) {
                absent(fixedGoal.distanceMeters, "fixedGoal.distanceMeters")
                check(finalGoal.durationMs == fixedGoal.durationMs, "finalGoal.durationMs", ValidationCodes.MISMATCH)
            } else if (axis == Axis.DISTANCE) {
                absent(fixedGoal.targetTimeMs, "fixedGoal.targetTimeMs")
                check(finalGoal.distanceMeters == fixedGoal.distanceMeters, "finalGoal.distanceMeters", ValidationCodes.MISMATCH)
            }
            when (kind) {
                JourneyKind.EXTEND -> required(finalGoal.distanceMeters, "finalGoal.distanceMeters")
                JourneyKind.REDUCE -> required(finalGoal.targetTimeMs, "finalGoal.targetTimeMs")
                JourneyKind.HOLD -> check(finalGoal == fixedGoal, "finalGoal", ValidationCodes.MISMATCH)
            }
            inRange(stageCount, 1..MAX_STAGE_COUNT, "stageCount")
            check((endedAt == null) == (endReason == null), "endReason", ValidationCodes.MISMATCH)
            notBefore(startedAt, endedAt, "endedAt")
        }

    companion object {
        const val MAX_STAGE_COUNT = 30
    }
}
