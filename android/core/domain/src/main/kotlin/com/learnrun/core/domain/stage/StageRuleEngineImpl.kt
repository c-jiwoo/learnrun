package com.learnrun.core.domain.stage

import com.learnrun.core.domain.assessment.LadderRecommender
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.InitialLadder
import com.learnrun.core.domain.port.StageDecision
import com.learnrun.core.domain.port.StageRuleEngine
import com.learnrun.core.domain.port.StartDecision
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.WeeklyRunGuide

class StageRuleEngineImpl(
    private val rules: LadderRules = DefaultLadderRules(),
    private val calculator: LadderCalculator = LadderCalculator(),
    private val planner: WeeklyPlanner = WeeklyPlanner(),
) : StageRuleEngine {
    // 주 전환·예약 적용은 T027·T071에서 구현한다.
    override fun prepare(
        state: StageState?,
        reservations: List<LadderReservation>,
        clock: Clock,
    ): StartDecision = StartDecision(state, reservations, replacement = null)

    // 판정 반영은 T041에서 구현한다. PENDING을 임의로 확정하지 않는다.
    override fun applyJudgement(
        state: StageState,
        run: RunRecord,
    ): StageDecision = StageDecision(judgement = run.judgement, stageState = null)

    override fun createInitialLadder(
        reservation: LadderReservation,
        choice: LadderChoice,
        weeklyFrequency: Int,
        clock: Clock,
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
