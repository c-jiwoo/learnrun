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

        // 007이 저장한 요약만 읽는다. 완료값이 없으면 호출 측에서 판정을 보류한다.
        if (intervals != null || tracking.intervals != null || tracking.intervalSummary != null) {
            return tracking.intervalSummary?.completed ?: false
        }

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
