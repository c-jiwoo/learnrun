package com.learnrun.core.domain.stage

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.Interval
import com.learnrun.core.domain.model.run.Tracking

class CompletionRule {
    fun isCompleted(
        start: GoalSnapshot,
        tracking: Tracking,
        intervals: List<Interval>? = tracking.intervals,
    ): Boolean {
        tracking.completed?.let { return it }

        // 인터벌의 옛 기록 계산은 T063에서 연결한다. 일반 달리기의 거리·시간으로 대신 판단하지 않는다.
        if (intervals != null || tracking.intervals != null || tracking.intervalSummary != null) return false

        val goal = start.goal ?: return false
        return when (goal.axis) {
            Axis.DURATION -> {
                tracking.durationGoalAchieved == true
            }

            Axis.DISTANCE, Axis.RECORD -> {
                val target = goal.distanceMeters ?: return false
                tracking.distanceMeters >= target
            }

            Axis.WEIGHT -> {
                false
            }
        }
    }
}
