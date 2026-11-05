package com.learnrun.app.navigation

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.TodayRunPlanReader
import com.learnrun.core.domain.stage.model.ChallengeAvailability
import com.learnrun.core.domain.stage.model.IntervalStyle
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
): TodayRunPlan = stageNavigationPlan(firstStage = 1, currentStage = current, completedRuns = completedRuns)

internal fun maximumStagePlan(
    atMaximum: Boolean = true,
    firstStage: Int = 31,
    firstDurationMs: Long = 720_000,
): TodayRunPlan = stageNavigationPlan(atMaximum, firstStage, firstDurationMs)

private fun stageNavigationPlan(
    atMaximum: Boolean = true,
    firstStage: Int = 31,
    firstDurationMs: Long = 720_000,
    currentStage: Int? = null,
    completedRuns: Int = 2,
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
            basis =
                LadderBasis(
                    Id(UUID(0, 1)),
                    ladderReservationId = Id(UUID(firstStage.toLong(), firstDurationMs)),
                    basisMeasurementId = Id(UUID(0, 3)),
                ),
            clock =
                object : Clock {
                    override fun now(): Instant = Instant.parse("2026-10-19T00:00:00Z")

                    override fun zoneId(): ZoneId = ZoneId.of("Asia/Seoul")
                },
        )
    val step = calculator.stepAt(ladder, currentStage ?: (ladder.maxStageNumber - if (atMaximum) 0 else 1))!!
    val target = calculator.stepAt(ladder, step.stageNumber + 1)
    val kind = if (completedRuns == 2 && target != null) RunSlotKind.CHALLENGE else RunSlotKind.MAINTENANCE
    val maintenance =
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
        )
    return TodayRunPlan(
        version = step.stageNumber.toLong() + completedRuns,
        readiness = StageReadiness.READY,
        axis = ladder.axis,
        currentStageNumber = step.stageNumber,
        ladderId = ladder.id,
        weekStart = LocalDate.of(2026, 10, 19),
        weeklyFrequency = 3,
        completedRuns = completedRuns,
        nextSlotIndex = completedRuns + 1,
        defaultKind = kind,
        defaultSelection = RunSelection(kind),
        selectableStages = firstStage..step.stageNumber,
        maintenance = maintenance,
        lowerStageTargets =
            (firstStage until step.stageNumber).associateWith { number ->
                val lower = requireNotNull(calculator.stepAt(ladder, number))
                maintenance.copy(selectedStageNumber = number, goal = lower.maintenanceGoal, paceRange = lower.paceRange)
            },
        challenge =
            target?.let { ChallengeAvailability.Available(it.stageNumber, it.maintenanceGoal, it.paceRange) }
                ?: ChallengeAvailability.MaxStageReached,
        // 홈에서 고를 수 있는 기록 도전 대상(현재 + 1 ~ 사다리 최고 단계, 004 FR-019).
        challengeTargets =
            (step.stageNumber + 1..ladder.maxStageNumber).associateWith { number ->
                val higher = requireNotNull(calculator.stepAt(ladder, number))
                maintenance.copy(
                    kind = RunSlotKind.CHALLENGE,
                    challengeStageNumber = number,
                    challengeGoal = higher.maintenanceGoal,
                    goal = higher.maintenanceGoal,
                    paceRange = higher.paceRange,
                )
            },
        intervalStyle = IntervalStyle.STANDARD,
    )
}
