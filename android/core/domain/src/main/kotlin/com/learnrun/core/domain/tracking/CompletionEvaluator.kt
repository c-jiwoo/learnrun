package com.learnrun.core.domain.tracking

import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.RunKind

/**
 * 축별 완료 여부(FR-039, research 8절). 시간 축은 연속 이동 기준, 거리·기록 줄이기·체중 줄이기는 달린 거리 ≥ 목표 거리다.
 * 측정은 003 기준을 쓰므로 여기서는 계산하지 않는다(null).
 */
object CompletionEvaluator {
    fun evaluate(
        kind: RunKind,
        goalSnapshot: GoalSnapshot,
        targetDistanceMeters: Double?,
        durationGoalAchieved: Boolean?,
        distanceMeters: Double,
        journeyKind: JourneyKind? = null,
        maxContinuousDistanceMeters: Double? = null,
    ): Boolean? {
        if (kind == RunKind.ASSESSMENT) return null
        val goal = goalSnapshot.goal ?: return null
        if (journeyKind == JourneyKind.HOLD && goal.axis == Axis.DISTANCE) {
            val target = goal.distanceMeters ?: targetDistanceMeters ?: return null
            return (maxContinuousDistanceMeters ?: 0.0) >= target
        }
        return when (goal.axis) {
            Axis.DURATION -> {
                durationGoalAchieved == true
            }

            Axis.DISTANCE, Axis.RECORD, Axis.WEIGHT -> {
                val target = goal.distanceMeters ?: targetDistanceMeters ?: return null
                distanceMeters >= target
            }
        }
    }

    /** 거리 축 목표 거리. 시간 축·측정은 null. */
    fun targetDistance(
        kind: RunKind,
        goalSnapshot: GoalSnapshot,
        targetDistanceMeters: Double?,
        journeyKind: JourneyKind? = null,
    ): Double? {
        if (kind == RunKind.ASSESSMENT) return null
        val goal = goalSnapshot.goal ?: return null
        return if (goal.axis == Axis.DURATION && journeyKind != JourneyKind.EXTEND) null else goal.distanceMeters ?: targetDistanceMeters
    }
}
