package com.learnrun.core.domain.stage

import com.learnrun.core.domain.assessment.LadderRecommender
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.ContinuousSegment
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.InitialLadder
import com.learnrun.core.domain.port.StageDecision
import com.learnrun.core.domain.port.StageRuleEngine
import com.learnrun.core.domain.port.StartDecision
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import com.learnrun.core.domain.stage.model.JudgementContext
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.StageRuleCursor
import com.learnrun.core.domain.stage.model.WeeklyPreparationContext
import com.learnrun.core.domain.stage.model.WeeklyRunGuide

class StageRuleEngineImpl(
    private val rules: LadderRules = DefaultLadderRules(),
    private val calculator: LadderCalculator = LadderCalculator(),
    private val planner: WeeklyPlanner = WeeklyPlanner(),
    private val replacementRule: DefaultLadderReplacementRule = DefaultLadderReplacementRule(calculator),
) : StageRuleEngine {
    // 주간·교체 입력이 없는 기존 호출은 저장값을 추측하지 않는다.
    override fun prepare(
        state: StageState?,
        reservations: List<LadderReservation>,
        clock: Clock,
    ): StartDecision = StartDecision(state, reservations, replacement = null)

    override fun prepare(
        state: StageState?,
        reservations: List<LadderReservation>,
        clock: Clock,
        weekly: WeeklyPreparationContext,
    ): StartDecision {
        val now = clock.now()
        val zone = clock.zoneId()
        val evaluationClock =
            object : Clock {
                override fun now() = now

                override fun zoneId() = zone
            }
        val replacementContext = weekly.replacement
        val replacement = replacementContext?.let { replacementRule.prepare(state, reservations, evaluationClock, it) }
        if (replacement?.failure != null) {
            return StartDecision(state, reservations, replacement = null, replacementFailure = replacement.failure)
        }
        val decision =
            StartDecision(
                stageState = replacement?.stageState ?: state,
                reservations = replacement?.reservations ?: reservations,
                replacement = replacement?.replacement,
                newLadder = replacement?.ladder,
                effectiveProfile = replacement?.effectiveProfile?.takeIf { it != replacementContext?.profile },
                appliedGoalChanges = replacement?.goalChanges.orEmpty().filter { it !in replacementContext?.goalChanges.orEmpty() },
                pendingReplacement = replacement?.pendingReplacement,
                reselectionRequired = replacement?.reselectionRequired ?: false,
            )
        val effectiveState = decision.stageState ?: return decision
        val frequency = replacement?.effectiveProfile?.weeklyFrequency ?: weekly.weeklyFrequency
        val week = WeekCalendar.weekOf(now, zone)
        val savedGuide = weekly.guide
        require(savedGuide == null || (savedGuide.userId == effectiveState.userId && savedGuide.weekStart == week)) {
            "Weekly guide must belong to the evaluated user and week"
        }
        val savedCursor = weekly.cursor
        require(savedCursor == null || savedCursor.userId == effectiveState.userId) {
            "Weekly cursor must belong to the evaluated user"
        }
        val guide =
            savedGuide ?: WeeklyRunGuide(
                userId = effectiveState.userId,
                weekStart = week,
                zoneId = zone,
                weeklyFrequency = frequency,
                axis = effectiveState.axis,
                slotKinds = planner.slotKinds(frequency),
                recognizedRunIds = emptySet(),
                lowerStageSuggestedAt = null,
                createdAt = now,
                revision = 0,
                updatedAt = now,
            )
        val preparedState =
            if (effectiveState.belongingWeek == week && effectiveState.weeklyCompletedRuns == guide.completedRuns) {
                effectiveState
            } else {
                effectiveState.copy(belongingWeek = week, weeklyCompletedRuns = guide.completedRuns)
            }
        val cursor =
            if (savedGuide == null || savedCursor == null || savedCursor.lastEvaluatedWeek != week || savedCursor.zoneId != zone) {
                StageRuleCursor(effectiveState.userId, now, week, zone)
            } else {
                null
            }
        return decision.copy(
            stageState = preparedState,
            weeklyGuide = if (savedGuide == null) guide else null,
            cursor = cursor,
        )
    }

    // 기존 호출에는 불변 사다리·소속 주·시각이 없으므로 PENDING을 임의로 확정하지 않는다.
    override fun applyJudgement(
        state: StageState,
        run: RunRecord,
    ): StageDecision = StageDecision(judgement = run.judgement, stageState = null)

    override fun applyJudgement(
        state: StageState,
        run: RunRecord,
        context: JudgementContext,
    ): StageDecision = JudgementRule(calculator = calculator).apply(state, run, context)

    override fun createInitialLadder(
        reservation: LadderReservation,
        choice: LadderChoice,
        weeklyFrequency: Int,
        clock: Clock,
        journeyGoal: Goal?,
        longestContinuous: ContinuousSegment?,
    ): InitialLadder {
        require(reservation.boundary == ReservationBoundary.INITIAL_SELECTION) { "Initial selection required" }
        require(choice != LadderChoice.KEEP) { "KEEP is unavailable for the first ladder" }
        val slots = planner.slotKinds(weeklyFrequency)
        val now = clock.now()
        val zone = clock.zoneId()
        val applicationClock =
            object : Clock {
                override fun now() = now

                override fun zoneId() = zone
            }
        val target = if (reservation.axis == Axis.RECORD) reservation.recommendedFirstGoal.distanceMeters else null
        val goal =
            if (choice == LadderChoice.EASIER) {
                LadderRecommender.easier(reservation.recommendedFirstGoal, reservation.axis, target, rules)
            } else {
                reservation.recommendedFirstGoal
            }
        val ladder =
            calculator.create(
                source = LadderSource.FIRST_ASSESSMENT,
                axis = reservation.axis,
                targetDistanceMeters = target,
                firstGoal = goal,
                firstPace = reservation.recommendedPace,
                firstStageNumber = 1,
                basis =
                    LadderBasis(
                        userId = reservation.userId,
                        ladderReservationId = reservation.id,
                        basisMeasurementId = reservation.measurementId,
                    ),
                clock = applicationClock,
                appliedProfileGoal =
                    AppliedProfileGoal.from(
                        reservation.axis,
                        reservation.goal,
                        if (reservation.axis == Axis.RECORD) reservation.goal?.distanceMeters ?: target else null,
                    ),
            )
        val first = checkNotNull(calculator.stepAt(ladder, 1))
        val guide =
            WeeklyRunGuide(
                userId = reservation.userId,
                weekStart = WeekCalendar.weekOf(now, zone),
                zoneId = zone,
                weeklyFrequency = weeklyFrequency,
                axis = reservation.axis,
                slotKinds = slots,
                recognizedRunIds = emptySet(),
                lowerStageSuggestedAt = null,
                createdAt = now,
                revision = 0,
                updatedAt = now,
            )
        return InitialLadder(
            ladderId = ladder.id,
            firstStageNumber = first.stageNumber,
            firstStageGoal = first.maintenanceGoal,
            challengeGoal = first.challengeGoal,
            targetPace = first.paceRange,
            ladder = ladder,
            firstGuide = guide,
        )
    }
}
