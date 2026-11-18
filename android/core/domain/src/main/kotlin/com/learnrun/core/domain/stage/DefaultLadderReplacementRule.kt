package com.learnrun.core.domain.stage

import com.learnrun.core.domain.assessment.AssessmentPlanFactory
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import com.learnrun.core.domain.stage.model.ReplacementDecision
import com.learnrun.core.domain.stage.model.ReplacementPreparationContext

/**
 * 003이 부르는 [LadderReplacementRule.checkReservation](FR-033)만 남긴 이전 교체 규칙. 003이 호출을 걷어내면 지운다(FR-042, T131).
 * 조회·출발 준비의 여정 전환은 [JourneyTransitionRule]이 맡고 [prepare]는 그 결과를 그대로 돌려준다.
 */
class DefaultLadderReplacementRule(
    calculator: LadderCalculator = LadderCalculator(),
) : LadderReplacementRule {
    private val transition = JourneyTransitionRule(calculator)

    override fun checkReservation(
        reservation: LadderReservation,
        effectiveAxis: Axis,
        effectiveGoal: Goal?,
        targetDistanceMeters: Double?,
    ): ReservationCheck {
        if (reservation.axis != effectiveAxis || effectiveAxis == Axis.WEIGHT) return ReservationCheck.Cancel
        val reservedDistance =
            if (reservation.axis == Axis.RECORD) {
                reservation.goal?.distanceMeters ?: reservation.recommendedFirstGoal.distanceMeters
            } else {
                null
            }
        return if (
            canonical(reservation.axis, reservation.goal, reservedDistance, reservation.userId) ==
            canonical(effectiveAxis, effectiveGoal, targetDistanceMeters, reservation.userId)
        ) {
            ReservationCheck.Keep
        } else {
            ReservationCheck.Cancel
        }
    }

    /** [JourneyTransitionRule.prepare]로 옮겼다. 재측정 교체 예약은 적용하지 않고 취소로 정리한다. */
    @Deprecated(
        "JourneyTransitionRule.prepare를 쓴다",
        ReplaceWith("JourneyTransitionRule(calculator).prepare(state, reservations, clock, context)"),
    )
    fun prepare(
        state: StageState?,
        reservations: List<LadderReservation>,
        clock: Clock,
        context: ReplacementPreparationContext,
    ): ReplacementDecision = transition.prepare(state, reservations, clock, context)

    private fun canonical(
        axis: Axis,
        goal: Goal?,
        distance: Double?,
        owner: Id,
    ): AppliedProfileGoal {
        require(axis != Axis.WEIGHT)
        val profile = UserProfile.initial(owner).copy(axis = axis, goal = goal, targetDistanceMeters = distance)
        return AppliedProfileGoal.from(axis, AssessmentPlanFactory.goalOf(profile), distance)
    }
}
