package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.ContinuousSegment
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.stage.model.StageLadder

/**
 * 여정 중간 재측정 수준(FR-041, US6-8, stage-interfaces §6). 설정·나의 기록의 실력 재기 결과에서 003이 부르고,
 * 003·011은 결과를 그대로 보여 준다. 순수 함수이며 현재 스테이지·여정을 바꾸지 않는다.
 * 입력이 규칙에 맞지 않으면 [JourneyValidationException]을 던진다(계약의 `Validation`).
 */
fun interface ReassessmentLevelRule {
    /**
     * [measurement]가 지금 여정([ladder]) 단계 목표를 채우는 가장 높은 단계를 [ReassessmentLevel.AtStage]로 낸다.
     * 1단계도 채우지 못할 때만 측정 기준 새 여정(`JourneyRules.firstJourney`)을 [ReassessmentLevel.BelowFirstStage]로 제안한다.
     * 처음 달려요 측정이면 [longestContinuous](003이 측정 run에서 다시 구한 가장 긴 연속 구간)가 있어야 한다.
     */
    fun evaluate(
        ladder: StageLadder,
        state: StageState,
        measurement: MeasurementResult,
        longestContinuous: ContinuousSegment?,
    ): ReassessmentLevel
}

sealed interface ReassessmentLevel {
    /** "지금은 n단계 수준이에요". 여정 마지막 단계보다 높게 내지 않는다. */
    data class AtStage(
        val stageNumber: Int,
    ) : ReassessmentLevel

    /** 측정값이 지금 여정 1단계보다 낮다. 받아들이면 003·004가 `source = REASSESSMENT` 여정을 만든다(T159). */
    data class BelowFirstStage(
        val proposal: JourneyPreview,
    ) : ReassessmentLevel
}

/**
 * [ReassessmentLevelRule]의 stage-2.0.0 구현. 수준 값은 쉬지 않고 달린 거리·시간이다. 일반 측정은 측정의 거리·시간,
 * 처음 달려요는 [ContinuousSegment]를 쓴다.
 *
 * - 늘리기: 측정 VDOT의 고정 시간 예상 거리 ≥ 단계 목표 거리(단계 목표 VDOT ≤ 측정 VDOT)
 * - 줄이기: 측정 VDOT의 고정 거리 예상 기록 ≤ 단계 목표 기록(단계 목표 VDOT ≤ 측정 VDOT)
 * - 버티기: 쉬지 않고 달린 시간(시간 고정)·거리(거리 고정) ≥ 단계 목표
 *
 * 예상 값은 0.9를 곱하지 않은 VDOT 환산값이다(FR-041은 "채우는 단계"를 묻고 1단계 비율은 새 여정을 만들 때만 쓴다).
 * 제안 여정의 고정값·최종 목표는 지금 여정 값이다. 다른 값으로 시작하려면 목표 변경(FR-042)을 쓴다.
 */
class DefaultReassessmentLevelRule(
    private val config: StageRuleConfig = StageRuleConfig.DEFAULT,
    private val calculator: LadderCalculator = LadderCalculator(config),
    private val journeyRules: JourneyRules = DefaultJourneyRules(config, calculator),
) : ReassessmentLevelRule {
    override fun evaluate(
        ladder: StageLadder,
        state: StageState,
        measurement: MeasurementResult,
        longestContinuous: ContinuousSegment?,
    ): ReassessmentLevel {
        if (!ladder.isJourney) invalid(ValidationCodes.NOT_ALLOWED, "ladder.ruleVersion")
        if (state.userId != ladder.userId) invalid(ValidationCodes.MISMATCH, "state.userId")
        if (state.ladderId != ladder.id) invalid(ValidationCodes.MISMATCH, "state.ladderId")
        if (measurement.userId != ladder.userId) invalid(ValidationCodes.MISMATCH, "measurement.userId")
        if (!measurement.valid) invalid(ValidationCodes.NOT_ALLOWED, "measurement.valid")
        val walkRun = measurement.configuration == AssessmentConfiguration.WALK_RUN
        if (walkRun && longestContinuous == null) invalid(ValidationCodes.REQUIRED, "longestContinuous")
        val (distance, durationMs) =
            if (walkRun) {
                requireNotNull(longestContinuous).distanceMeters to longestContinuous.durationMs
            } else {
                measurement.distanceMeters to measurement.sustainedMs
            }
        val field = if (walkRun) "longestContinuous" else "measurement"
        if (!distance.isFinite() || distance <= 0.0) invalid(ValidationCodes.OUT_OF_RANGE, "$field.distanceMeters")
        if (durationMs <= 0L) invalid(ValidationCodes.OUT_OF_RANGE, "$field.durationMs")

        val kind = ladder.kind ?: invalid(ValidationCodes.REQUIRED, "ladder.kind")
        val vdot = Vdot.of(distance, durationMs.toDouble())
        val level =
            (ladder.maxStageNumber downTo 1).firstOrNull { n ->
                val goal = requireNotNull(calculator.stepAt(ladder, n)).maintenanceGoal
                meets(kind, goal, vdot, distance, durationMs)
            }
        if (level != null) return ReassessmentLevel.AtStage(level)
        val target =
            if (ladder.axis == Axis.DURATION) {
                ProfileStageTarget(
                    Axis.DURATION,
                    Goal(Axis.DURATION, durationMs = ladder.fixedDurationMs, distanceMeters = ladder.finalTargetDistanceMeters),
                    null,
                )
            } else {
                ProfileStageTarget(
                    Axis.DISTANCE,
                    Goal(Axis.DISTANCE, distanceMeters = ladder.targetDistanceMeters, targetTimeMs = ladder.finalTargetRecordMs),
                    null,
                )
            }
        return ReassessmentLevel.BelowFirstStage(journeyRules.firstJourney(measurement, target, longestContinuous))
    }

    private fun meets(
        kind: JourneyKind,
        goal: Goal,
        vdot: Double,
        distance: Double,
        durationMs: Long,
    ): Boolean =
        when (kind) {
            // 예상 값을 이분법으로 역산하지 않고 단계 목표의 VDOT와 견준다. 같은 식이라 결과는 같고 역산 오차가 없다.
            JourneyKind.EXTEND -> {
                Vdot.of(requireNotNull(goal.distanceMeters), requireNotNull(goal.durationMs).toDouble()) <= vdot + config.tolerance
            }

            JourneyKind.REDUCE -> {
                Vdot.of(requireNotNull(goal.distanceMeters), requireNotNull(goal.targetTimeMs).toDouble()) <= vdot + config.tolerance
            }

            JourneyKind.HOLD -> {
                goal.durationMs?.let { durationMs >= it } ?: (distance >= requireNotNull(goal.distanceMeters) - config.tolerance)
            }
        }

    private fun invalid(
        code: String,
        field: String,
    ): Nothing = throw JourneyValidationException(code, field)
}
