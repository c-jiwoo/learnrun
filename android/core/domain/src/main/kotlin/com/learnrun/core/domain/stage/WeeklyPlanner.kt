package com.learnrun.core.domain.stage

import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.stage.model.RunSlotKind

/** FR-002·FR-022의 주간 기본 배치. 인터벌은 자동 배치하지 않는다. */
class WeeklyPlanner {
    fun slotKinds(weeklyFrequency: Int): List<RunSlotKind> {
        require(weeklyFrequency in UserProfile.WEEKLY_FREQUENCY) { "Weekly frequency must be in ${UserProfile.WEEKLY_FREQUENCY}" }
        return List(weeklyFrequency) { index ->
            if (index == weeklyFrequency - 1) RunSlotKind.CHALLENGE else RunSlotKind.MAINTENANCE
        }
    }

    fun nextSlotIndex(completedRuns: Int): Int {
        require(completedRuns >= 0) { "Completed runs must be non-negative" }
        return Math.addExact(completedRuns, 1)
    }

    fun nextDefaultKind(
        weeklyFrequency: Int,
        completedRuns: Int,
    ): RunSlotKind = slotKinds(weeklyFrequency).getOrElse(nextSlotIndex(completedRuns) - 1) { RunSlotKind.MAINTENANCE }
}
