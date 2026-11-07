package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.stage.ContinuousSegment
import com.learnrun.core.domain.model.stage.Journey
import com.learnrun.core.domain.model.stage.JourneyEndReason
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.JourneyStartBasis
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReplacementHistory
import com.learnrun.core.domain.model.stage.LadderReplacementReason
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import com.learnrun.core.domain.stage.model.JourneyEnding
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.StageLadder

/**
 * 여정 중간 재측정의 새 여정 수락(FR-035·041, stage-interfaces §6). 003 재측정 결과 화면에서 사용자가 새 여정 제안을 받아들일 때
 * 003이 부른다. 004가 제안 예약(`LadderReservation`, AWAITING_SELECTION)을 APPLIED로 바꾸는 같은 Room 트랜잭션에서
 * `source = REASSESSMENT` 여정, 001 Journey 종료·생성, StageState(`assessmentId` 갱신), 교체 이력(REASSESSMENT)을 함께 저장한다.
 * 받아들이지 않으면 이 함수를 부르지 않는다(003이 예약을 CANCELLED로만 바꾼다).
 */
interface ReassessmentJourneyRepository {
    /**
     * [journeyGoal]은 30단계로 못 닿을 때 고른 중간 목표(null이면 기본 선택), [longestContinuous]는 처음 달려요 재측정이면
     * 003이 측정 run에서 다시 구한 가장 긴 연속 구간이다. 저장한 StageState를 돌려준다.
     */
    suspend fun acceptReassessmentJourney(
        reservationId: Id,
        journeyGoal: Goal? = null,
        longestContinuous: ContinuousSegment? = null,
    ): DomainResult<StageState>
}

/** [ReassessmentJourneyRule.accept] 결과. 저장소가 한 트랜잭션에 저장한다. */
data class ReassessmentJourneyStart(
    val ladder: StageLadder,
    val journey: Journey,
    val ending: JourneyEnding?,
    val history: LadderReplacementHistory,
    val state: StageState,
    val reservation: LadderReservation,
)

/**
 * 재측정 새 여정 규칙. 측정이 지금 여정 1단계보다 낮을 때만([ReassessmentLevel.BelowFirstStage]) 그 제안으로 새 여정을 만든다.
 * 제안의 고정값·최종 목표는 지금 여정 값이다. 입력이 맞지 않으면 [JourneyValidationException]이다.
 */
class ReassessmentJourneyRule(
    private val calculator: LadderCalculator = LadderCalculator(),
    private val journeyRules: JourneyRules = DefaultJourneyRules(calculator = calculator),
    private val levelRule: ReassessmentLevelRule = DefaultReassessmentLevelRule(calculator = calculator, journeyRules = journeyRules),
) {
    fun accept(
        state: StageState,
        ladder: StageLadder,
        reservation: LadderReservation,
        measurement: MeasurementResult,
        journeyGoal: Goal?,
        longestContinuous: ContinuousSegment?,
        clock: Clock,
    ): ReassessmentJourneyStart {
        val owner = state.userId
        if (reservation.userId != owner || measurement.userId != owner ||
            ladder.userId != owner
        ) {
            invalid(ValidationCodes.MISMATCH, "userId")
        }
        if (reservation.status != LadderReservationStatus.AWAITING_SELECTION) invalid(ValidationCodes.INVALID_TRANSITION, "status")
        // 1.6.0부터 새 여정 제안은 다음 출발 때 적용하지 않는다(NEXT_STAGE_RUN·RESERVED 폐지).
        if (reservation.boundary != ReservationBoundary.INITIAL_SELECTION) invalid(ValidationCodes.NOT_ALLOWED, "boundary")
        if (reservation.measurementId != measurement.id) invalid(ValidationCodes.MISMATCH, "measurementId")
        if (measurement.type != MeasurementType.REASSESSMENT) invalid(ValidationCodes.NOT_ALLOWED, "measurement.type")
        if (!ladder.isJourney || ladder.id != state.ladderId) invalid(ValidationCodes.NOT_ALLOWED, "ladder")
        val proposal =
            when (val level = levelRule.evaluate(ladder, state, measurement, longestContinuous)) {
                // 1단계 이상을 채우면 새 여정 없이 지금 스테이지를 유지한다(FR-041).
                is ReassessmentLevel.AtStage -> invalid(ValidationCodes.NOT_ALLOWED, "reservation")

                is ReassessmentLevel.BelowFirstStage -> level.proposal
            }
        // 003이 보여 준 제안과 같은 여정이어야 한다.
        if (reservation.recommendedFirstGoal != proposal.firstStageGoal) invalid(ValidationCodes.MISMATCH, "recommendedFirstGoal")
        if (reservation.journeyKind != null && reservation.journeyKind != proposal.kind) invalid(ValidationCodes.MISMATCH, "journeyKind")
        val chosen = journeyRules.selectJourneyGoal(proposal, journeyGoal ?: proposal.defaultIntermediate)
        val now = clock.now()
        val week = WeekCalendar.weekOf(now, clock.zoneId())
        val target = NextGoalInput(chosen.axis, chosen.fixedGoal, chosen.finalTarget).target()
        val next =
            calculator.createJourney(
                plan = chosen.plan,
                source = LadderSource.REASSESSMENT,
                previous = ladder,
                finalTarget = chosen.finalTarget,
                intermediateGoal = chosen.intermediateGoal,
                basis = LadderBasis(userId = owner, ladderReservationId = reservation.id, basisMeasurementId = measurement.id),
                clock = clock,
                appliedProfileGoal = AppliedProfileGoal.forJourney(target),
            )
        val step = requireNotNull(calculator.stepAt(next, 1))
        val journey =
            Journey(
                id = requireNotNull(next.journeyId),
                userId = owner,
                kind = chosen.kind,
                axis = next.axis,
                fixedGoal = chosen.fixedGoal,
                // 001 Journey는 버티기 finalGoal을 고정값으로 둔다. 중간 목표는 사다리 journeyGoal에만 있다.
                finalGoal = if (chosen.kind == JourneyKind.HOLD) chosen.fixedGoal else chosen.journeyGoal,
                ladderId = next.id,
                stageCount = next.maxStageNumber,
                startBasis = JourneyStartBasis.MEASUREMENT,
                startBasisId = measurement.id,
                startedAt = now,
                endedAt = null,
                endReason = null,
            )
        require(journey.validate() is DomainResult.Success) { "Invalid reassessment journey" }
        val history =
            LadderReplacementHistory(
                id = LadderIds.replacementHistoryId(ladder.id, next.id),
                userId = owner,
                previousLadderId = ladder.id,
                newLadderId = next.id,
                reason = LadderReplacementReason.REASSESSMENT,
                referenceRunId = measurement.runId,
                goalChangeReservationId = null,
                selectedAt = now,
                appliedAt = now,
                appliedWeek = week,
                previousLastStageNumber = state.currentStageNumber,
                newStartStageNumber = next.firstStageNumber,
                newAxis = next.axis,
                newGoal = next.firstStageGoal,
                previousJourneyId = ladder.journeyId,
                newJourneyId = journey.id,
                newJourneyKind = journey.kind,
                referenceMeasurementId = measurement.id,
            )
        require(history.validate() is DomainResult.Success) { "Invalid reassessment history" }
        return ReassessmentJourneyStart(
            ladder = next,
            journey = journey,
            ending = ladder.journeyId?.let { JourneyEnding(it, now, JourneyEndReason.REASSESSMENT) },
            history = history,
            state =
                state.copy(
                    currentStageNumber = 1,
                    reachedAt = now,
                    axis = next.axis,
                    maintenanceGoal = step.maintenanceGoal,
                    challengeGoal = step.challengeGoal,
                    targetPace = step.paceRange,
                    ladderId = next.id,
                    firstStageNumber = 1,
                    firstStageGoal = next.firstStageGoal,
                    assessmentId = measurement.id,
                    journeyId = journey.id,
                    journeyKind = journey.kind,
                ),
            reservation =
                reservation.copy(
                    choice = LadderChoice.DEFAULT,
                    selectedFirstGoal = next.firstStageGoal,
                    selectedAt = now,
                    status = LadderReservationStatus.APPLIED,
                    appliedLadderId = next.id,
                    startStageNumber = 1,
                    appliedAt = now,
                    appliedWeek = week,
                    appliedJourneyId = journey.id,
                    journeyKind = journey.kind,
                ),
        )
    }

    private fun invalid(
        code: String,
        field: String,
    ): Nothing = throw JourneyValidationException(code, field)
}
