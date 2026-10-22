package com.learnrun.core.domain.stage.model

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validated
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal

/** null인 래퍼는 이전 저장값의 미확인 상태, goal=null은 목표를 설정하지 않은 프로필이다. */
data class AppliedProfileGoal(
    val axis: Axis,
    val goal: Goal?,
    val targetDistanceMeters: Double?,
) {
    fun validate(): DomainResult<AppliedProfileGoal> =
        validated {
            check(axis != Axis.WEIGHT, "axis", ValidationCodes.NOT_ALLOWED)
            goal?.let {
                nested("goal", it.validate())
                check(it.axis == axis, "goal.axis", ValidationCodes.MISMATCH)
            }
            if (axis == Axis.RECORD) {
                required(targetDistanceMeters, "targetDistanceMeters")
                number(targetDistanceMeters, "targetDistanceMeters", exclusiveMin = 0.0)
                goal?.let { check(it.distanceMeters == targetDistanceMeters, "targetDistanceMeters", ValidationCodes.MISMATCH) }
            } else {
                absent(targetDistanceMeters, "targetDistanceMeters")
            }
        }

    companion object {
        /** 단계 목표나 수정 시각 대신 프로필 축에 해당하는 값만 보관한다. */
        fun from(
            axis: Axis,
            goal: Goal?,
            targetDistanceMeters: Double? = null,
        ): AppliedProfileGoal {
            require(goal == null || goal.axis == axis) { "Profile goal must match the axis" }
            val canonicalGoal =
                goal?.let {
                    when (axis) {
                        Axis.DURATION -> Goal(axis, durationMs = it.durationMs)
                        Axis.DISTANCE -> Goal(axis, distanceMeters = it.distanceMeters)
                        Axis.RECORD -> Goal(axis, distanceMeters = it.distanceMeters, targetTimeMs = it.targetTimeMs)
                        Axis.WEIGHT -> throw IllegalArgumentException("WEIGHT is not a running stage axis")
                    }
                }
            return AppliedProfileGoal(
                axis,
                canonicalGoal,
                if (axis == Axis.RECORD) targetDistanceMeters ?: canonicalGoal?.distanceMeters else null,
            ).also { require(it.validate() is DomainResult.Success) { "Invalid applied profile goal" } }
        }
    }
}
