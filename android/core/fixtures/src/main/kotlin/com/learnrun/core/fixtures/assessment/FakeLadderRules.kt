package com.learnrun.core.fixtures.assessment

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.stage.GoalStep
import com.learnrun.core.domain.stage.LadderReplacementRule
import com.learnrun.core.domain.stage.LadderRules
import com.learnrun.core.domain.stage.ReservationCheck

/**
 * 004 구현 전 [LadderRules] 대역. 수치는 004 FR-007·FR-010 초안 값이다.
 * - 한 칸: DURATION 2분, DISTANCE 0.3km, RECORD 1분. WEIGHT는 사다리 대상이 아니다.
 * - 범위: 시간 1~120분, 거리 100m~42.195km, 기록 1초 이상
 */
class FakeLadderRules : LadderRules {
    override val ruleVersion: String = "fake-ladder-1"

    override fun increment(axis: Axis): GoalStep =
        when (axis) {
            Axis.DURATION -> {
                GoalStep(axis, DURATION_STEP_MS)
            }

            Axis.DISTANCE -> {
                GoalStep(axis, DISTANCE_STEP_METERS)
            }

            Axis.RECORD -> {
                GoalStep(axis, RECORD_STEP_MS)
            }

            Axis.WEIGHT -> {
                error("WEIGHT is not a running stage axis")
            }
        }

    override fun clamp(
        axis: Axis,
        goal: Goal,
        targetDistanceMeters: Double?,
    ): Goal =
        when (axis) {
            Axis.DURATION -> {
                goal.copy(durationMs = goal.durationMs?.coerceIn(MIN_DURATION_MS, MAX_DURATION_MS))
            }

            Axis.DISTANCE -> {
                goal.copy(distanceMeters = goal.distanceMeters?.coerceIn(MIN_DISTANCE_METERS, MAX_DISTANCE_METERS))
            }

            Axis.WEIGHT -> {
                error("WEIGHT is not a running stage axis")
            }

            Axis.RECORD -> {
                goal.copy(
                    distanceMeters = targetDistanceMeters ?: goal.distanceMeters,
                    targetTimeMs = goal.targetTimeMs?.coerceAtLeast(MIN_RECORD_MS),
                )
            }
        }

    override fun nextStageGoal(
        axis: Axis,
        goal: Goal,
        targetDistanceMeters: Double?,
    ): Goal? {
        val step = increment(axis).amount
        return when (axis) {
            Axis.DURATION -> {
                goal.durationMs?.takeIf { it < MAX_DURATION_MS }?.let { goal.copy(durationMs = minOf(it + step, MAX_DURATION_MS)) }
            }

            Axis.DISTANCE -> {
                goal.distanceMeters
                    ?.takeIf { it < MAX_DISTANCE_METERS }
                    ?.let { goal.copy(distanceMeters = minOf(it + step, MAX_DISTANCE_METERS)) }
            }

            Axis.WEIGHT -> {
                error("WEIGHT is not a running stage axis")
            }

            Axis.RECORD -> {
                goal.targetTimeMs?.takeIf { it > MIN_RECORD_MS }?.let { goal.copy(targetTimeMs = maxOf(it - step, MIN_RECORD_MS)) }
            }
        }
    }

    companion object {
        const val DURATION_STEP_MS = 2L * 60_000
        const val DISTANCE_STEP_METERS = 300L
        const val RECORD_STEP_MS = 60_000L
        const val MIN_DURATION_MS = 60_000L
        const val MAX_DURATION_MS = 120L * 60_000
        const val MIN_DISTANCE_METERS = 100.0
        const val MAX_DISTANCE_METERS = 42_195.0
        const val MIN_RECORD_MS = 1_000L
    }
}

/**
 * 004 `LadderReplacementRule.checkReservation` 대역. 예약 당시 축·목표와 지금 값이 다르면 Cancel, 같으면 Keep이다.
 * 주간 빈도는 비교하지 않으므로 빈도만 바뀌면 Keep이다. [override]를 넣으면 그 값을 그대로 돌려준다.
 */
class FakeLadderReplacementRule(
    var override: ReservationCheck? = null,
) : LadderReplacementRule {
    val calls = mutableListOf<LadderReservation>()

    override fun checkReservation(
        reservation: LadderReservation,
        effectiveAxis: Axis,
        effectiveGoal: Goal?,
        targetDistanceMeters: Double?,
    ): ReservationCheck {
        calls += reservation
        override?.let { return it }
        val same = reservation.axis == effectiveAxis && reservation.goal == effectiveGoal
        return if (same) ReservationCheck.Keep else ReservationCheck.Cancel
    }
}
