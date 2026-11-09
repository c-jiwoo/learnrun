package com.learnrun.core.domain.tracking

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.JourneyKind

/**
 * 여정별 완료 여부(FR-039). 시간 고정은 연속 시간, 거리 버티기는 최장 연속 거리, 줄이기는 총 거리 기준이다.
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

    /** 화면에 보여 줄 목표 거리. 늘리기도 목표 거리를 보여 주지만 완료 기준은 고정 시간이다. */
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
