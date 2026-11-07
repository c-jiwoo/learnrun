package com.learnrun.core.domain.stage

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.stage.JourneyKind

/**
 * 완료 판단(research §5, FR-011·FR-036·FR-037). 006이 쓴 `tracking.completed`가 있으면 그대로 쓰고,
 * 값이 없는 기록만 시작 당시 여정 종류([journeyKind])로 기준을 골라 계산한다. 004는 `completed`를 쓰지 않는다.
 */
class CompletionRule {
    fun isCompleted(
        start: GoalSnapshot,
        tracking: Tracking,
        journeyKind: JourneyKind? = null,
    ): Boolean {
        tracking.completed?.let { return it }

        val goal = start.goal ?: return false
        if (journeyKind != null && !journeyKind.accepts(goal.axis)) return false
        return when (goal.axis) {
            // 늘리기·시간 버티기·stage-1.x 시간 기록. 최대 연속 이동 시간 ≥ 고정 시간(006 FR-038).
            Axis.DURATION -> {
                tracking.durationGoalAchieved == true
            }

            Axis.DISTANCE -> {
                val target = goal.distanceMeters ?: return false
                if (journeyKind == JourneyKind.HOLD) {
                    // 거리 버티기는 쉬지 않고 이어 간 구간의 거리로 본다(FR-036, 001 1.6.0).
                    val continuous = tracking.maxContinuousDistanceMeters ?: return false
                    continuous >= target
                } else {
                    // 줄이기·stage-1.x 거리 기록은 총 거리가 고정 거리 이상이면 완료다.
                    tracking.distanceMeters >= target
                }
            }

            // stage-1.x RECORD 기록은 줄이기와 같이 목표 거리를 채웠는지로 본다.
            Axis.RECORD -> {
                val target = goal.distanceMeters ?: return false
                tracking.distanceMeters >= target
            }

            Axis.WEIGHT -> {
                false
            }
        }
    }
}
