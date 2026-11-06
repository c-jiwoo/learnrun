package com.learnrun.core.domain.stage

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.Tracking

class CompletionRule {
    fun isCompleted(
        start: GoalSnapshot,
        tracking: Tracking,
    ): Boolean {
        tracking.completed?.let { return it }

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
