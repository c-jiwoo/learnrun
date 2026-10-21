package com.learnrun.app.navigation

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.stage.TodayRunPlanReader
import com.learnrun.core.domain.stage.model.ChallengeAvailability
import com.learnrun.core.domain.stage.model.ResolvedRunTarget
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.TodayRunPlan
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import java.time.LocalDate
import java.util.UUID

internal class FakeTodayRunPlanReader(
    initial: TodayRunPlan? = null,
) : TodayRunPlanReader {
    private val plans = MutableSharedFlow<TodayRunPlan>(replay = 1)

    init {
        initial?.let(::publish)
    }

    fun publish(plan: TodayRunPlan) {
        check(plans.tryEmit(plan))
    }

    override fun observe(): Flow<TodayRunPlan> = plans
}

internal fun readyStagePlan(
    completedRuns: Int = 0,
    current: Int = 5,
): TodayRunPlan {
    val ladderId = Id(UUID.fromString("34343434-3434-4434-8434-000000000001"))
    val pace = PaceRange(345.0, 375.0)
    val goal = Goal(Axis.DURATION, durationMs = 1_200_000L + (current - 5) * 120_000L)
    val kind = if (completedRuns == 2) RunSlotKind.CHALLENGE else RunSlotKind.MAINTENANCE
    return TodayRunPlan(
        version = current.toLong() + completedRuns,
        readiness = StageReadiness.READY,
        axis = Axis.DURATION,
        currentStageNumber = current,
        ladderId = ladderId,
        weekStart = LocalDate.of(2026, 10, 19),
        weeklyFrequency = 3,
        completedRuns = completedRuns,
        nextSlotIndex = completedRuns + 1,
        defaultKind = kind,
        defaultSelection = RunSelection(kind),
        selectableStages = 1..current,
        maintenance =
            ResolvedRunTarget(
                kind = RunSlotKind.MAINTENANCE,
                axis = Axis.DURATION,
                targetDistanceMeters = null,
                ladderId = ladderId,
                currentStageNumber = current,
                selectedStageNumber = current,
                challengeStageNumber = null,
                challengeGoal = null,
                goal = goal,
                paceRange = pace,
                intervalStyle = null,
            ),
        challenge =
            ChallengeAvailability.Available(
                targetStage = current + 1,
                goal = goal.copy(durationMs = requireNotNull(goal.durationMs) + 120_000L),
                paceRange = pace,
            ),
    )
}
