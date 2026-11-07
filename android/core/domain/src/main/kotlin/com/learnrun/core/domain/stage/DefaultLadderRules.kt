package com.learnrun.core.domain.stage

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal

/** 003이 읽는 004 FR-007·010의 수치 규칙. 사다리별 단계 수 제한은 [LadderCalculator]가 판단한다. */
class DefaultLadderRules : LadderRules {
    private val config = StageRuleConfig.DEFAULT

    // 고정 폭 증가분은 stage-1.0.0 규칙이다. 003이 JourneyRules로 옮겨 가면 이 구현과 함께 지운다.
    override val ruleVersion: String = StageRuleConfig.LEGACY_RULE_VERSION

    override fun increment(axis: Axis): GoalStep =
        GoalStep(
            axis,
            when (axis) {
                Axis.DURATION -> config.durationStepMs
                Axis.DISTANCE -> config.distanceStepMeters
                Axis.RECORD -> config.recordStepMs
                Axis.WEIGHT -> throw IllegalArgumentException("WEIGHT is not a running stage axis")
            },
        )

    override fun clamp(
        axis: Axis,
        goal: Goal,
        targetDistanceMeters: Double?,
    ): Goal {
        require(goal.axis == axis) { "The goal must match the stage axis" }
        return when (axis) {
            Axis.DURATION -> {
                goal.copy(durationMs = requireNotNull(goal.durationMs).coerceIn(config.minDurationMs, config.maxDurationMs))
            }

            Axis.DISTANCE -> {
                val distance = requireNotNull(goal.distanceMeters)
                require(distance.isFinite()) { "The goal distance must be finite" }
                goal.copy(distanceMeters = distance.coerceIn(config.minDistanceMeters, config.maxDistanceMeters))
            }

            Axis.RECORD -> {
                val distance = requireNotNull(targetDistanceMeters ?: goal.distanceMeters)
                require(distance.isFinite() && distance > 0.0) { "A record goal requires a positive finite target distance" }
                goal.copy(
                    distanceMeters = distance,
                    targetTimeMs = requireNotNull(goal.targetTimeMs).coerceAtLeast(config.minRecordMs),
                )
            }

            Axis.WEIGHT -> {
                throw IllegalArgumentException("WEIGHT is not a running stage axis")
            }
        }
    }

    override fun nextStageGoal(
        axis: Axis,
        goal: Goal,
        targetDistanceMeters: Double?,
    ): Goal? {
        val current = clamp(axis, goal, targetDistanceMeters)
        val step = increment(axis).amount
        val next =
            when (axis) {
                Axis.DURATION -> {
                    current.copy(durationMs = minOf(requireNotNull(current.durationMs) + step, config.maxDurationMs))
                }

                Axis.DISTANCE -> {
                    current.copy(distanceMeters = minOf(requireNotNull(current.distanceMeters) + step, config.maxDistanceMeters))
                }

                Axis.RECORD -> {
                    current.copy(targetTimeMs = maxOf(requireNotNull(current.targetTimeMs) - step, config.minRecordMs))
                }

                Axis.WEIGHT -> {
                    throw IllegalArgumentException("WEIGHT is not a running stage axis")
                }
            }
        return next.takeIf { it != current }
    }
}
