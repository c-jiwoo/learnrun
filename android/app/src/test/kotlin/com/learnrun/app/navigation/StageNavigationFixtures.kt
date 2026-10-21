package com.learnrun.app.navigation

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.TodayRunPlanReader
import com.learnrun.core.domain.stage.model.ChallengeAvailability
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.ResolvedRunTarget
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.TodayRunPlan
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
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

internal fun maximumStagePlan(
    atMaximum: Boolean = true,
    firstStage: Int = 31,
    firstDurationMs: Long = 720_000,
): TodayRunPlan {
    val calculator = LadderCalculator()
    val ladder =
        calculator.create(
            source = if (firstStage == 1) LadderSource.FIRST_ASSESSMENT else LadderSource.REASSESSMENT,
            axis = Axis.DURATION,
            targetDistanceMeters = null,
            firstGoal = Goal(Axis.DURATION, durationMs = firstDurationMs),
            firstPace = PaceRange(345.0, 375.0),
            firstStageNumber = firstStage,
            basis = LadderBasis(Id(UUID(0, 1)), ladderReservationId = Id(UUID(0, 2)), basisMeasurementId = Id(UUID(0, 3))),
            clock =
                object : Clock {
                    override fun now(): Instant = Instant.parse("2026-10-19T00:00:00Z")

                    override fun zoneId(): ZoneId = ZoneId.of("Asia/Seoul")
                },
        )
    val step = calculator.stepAt(ladder, ladder.maxStageNumber - if (atMaximum) 0 else 1)!!
    val target = calculator.stepAt(ladder, step.stageNumber + 1)
    val kind = if (atMaximum) RunSlotKind.MAINTENANCE else RunSlotKind.CHALLENGE
    return TodayRunPlan(
        version = step.stageNumber.toLong(),
        readiness = StageReadiness.READY,
        axis = ladder.axis,
        currentStageNumber = step.stageNumber,
        ladderId = ladder.id,
        weekStart = LocalDate.of(2026, 10, 19),
        weeklyFrequency = 3,
        completedRuns = 2,
        nextSlotIndex = 3,
        defaultKind = kind,
        defaultSelection = RunSelection(kind),
        selectableStages = firstStage..step.stageNumber,
        maintenance =
            ResolvedRunTarget(
                kind = RunSlotKind.MAINTENANCE,
                axis = ladder.axis,
                targetDistanceMeters = ladder.targetDistanceMeters,
                ladderId = ladder.id,
                currentStageNumber = step.stageNumber,
                selectedStageNumber = step.stageNumber,
                challengeStageNumber = null,
                challengeGoal = null,
                goal = step.maintenanceGoal,
                paceRange = step.paceRange,
                intervalStyle = null,
            ),
        challenge =
            target?.let { ChallengeAvailability.Available(it.stageNumber, it.maintenanceGoal, it.paceRange) }
                ?: ChallengeAvailability.MaxStageReached,
    )
}
