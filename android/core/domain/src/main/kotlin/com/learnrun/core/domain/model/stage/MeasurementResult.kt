package com.learnrun.core.domain.model.stage

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validated
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import java.time.Instant

enum class MeasurementType {
    FIRST,
    REASSESSMENT,
}

enum class AssessmentConfiguration {
    WALK_RUN,
    COMFORTABLE,
}

enum class MeasurementEndReason {
    USER,
    STOP,
    GOAL,
    SAFETY_LIMIT,
    APP_EXIT,
    PERMISSION_REVOKED,
}

/** 측정 결과(data-model 9절). 한 측정 run에 하나. 003이 만들고 004·011이 읽는다. */
data class MeasurementResult(
    val id: Id,
    val userId: Id,
    val runId: Id,
    val type: MeasurementType,
    val configuration: AssessmentConfiguration,
    val sustainedMs: Long,
    val distanceMeters: Double,
    val comfortablePaceSecPerKm: Double?,
    val endReason: MeasurementEndReason,
    val perceivedExertion: Int?,
    val valid: Boolean,
    val invalidReason: String?,
    val measuredAt: Instant,
    val axis: Axis,
    val goal: Goal?,
    // 거리 고정(이전 RECORD 포함) 유효 측정에서 목표 거리보다 짧을 때 003이 계산한 예상 기록.
    val estimatedTargetTimeMs: Long?,
    val stageRuleVersion: String? = null,
) {
    fun validate(): DomainResult<MeasurementResult> =
        validated {
            atLeast(sustainedMs, 0, "sustainedMs")
            number(distanceMeters, "distanceMeters", min = 0.0)
            number(comfortablePaceSecPerKm, "comfortablePaceSecPerKm", exclusiveMin = 0.0)
            inRange(perceivedExertion, 1..5, "perceivedExertion")
            if (valid) {
                required(perceivedExertion, "perceivedExertion")
                absent(invalidReason, "invalidReason")
            } else {
                absent(perceivedExertion, "perceivedExertion")
                required(invalidReason, "invalidReason")
            }
            goal?.let {
                nested("goal", it.validate())
                check(it.axis == axis, "goal.axis", ValidationCodes.MISMATCH)
            }
            atLeast(estimatedTargetTimeMs, 1, "estimatedTargetTimeMs")
            if (!valid || axis !in setOf(Axis.DISTANCE, Axis.RECORD)) absent(estimatedTargetTimeMs, "estimatedTargetTimeMs")
        }
}
