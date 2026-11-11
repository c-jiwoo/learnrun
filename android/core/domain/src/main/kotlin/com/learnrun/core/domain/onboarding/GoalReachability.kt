package com.learnrun.core.domain.onboarding

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.stage.DefaultJourneyRules
import com.learnrun.core.domain.stage.JourneyBasis
import com.learnrun.core.domain.stage.JourneyBasisRules
import com.learnrun.core.domain.stage.JourneyGoalUnit
import com.learnrun.core.domain.stage.JourneyPreview
import com.learnrun.core.domain.stage.JourneyRules
import com.learnrun.core.domain.stage.ProfileStageTarget
import com.learnrun.core.domain.stage.StageRuleConfig
import com.learnrun.core.domain.stage.model.AppliedProfileGoal

/**
 * 설정에서 바꾼 목표로 새 여정을 만들면 넣은 최종 목표에 30단계로 닿는지 미리 본다(002 FR-018·029, 004 FR-010·042).
 * 근거와 1단계는 004 목표 변경 여정([JourneyRules.goalChangeJourney])과 같은 규칙으로 구한다. 저장하지 않는다.
 */
class GoalReachability(
    private val journeyRules: JourneyRules = DefaultJourneyRules(),
    private val config: StageRuleConfig = StageRuleConfig.DEFAULT,
) {
    /**
     * [target]으로 만들 여정 미리보기. 근거가 없거나 규칙으로 1단계를 풀 수 없으면 null이다.
     * 첫 여정 전(스테이지 없음)이면 저장소가 기록 없이 마지막 유효 측정만 넘기므로 003 첫 여정과 같은 값이 된다.
     */
    fun preview(
        basis: GoalJourneyBasis,
        target: ProfileStageTarget,
    ): JourneyPreview? =
        try {
            val journeyProfile = AppliedProfileGoal.forJourney(target, config)
            val journeyTarget = ProfileStageTarget(journeyProfile.axis, journeyProfile.goal, null)
            val run = JourneyBasisRules.latestPassedChallenge(basis.runs, basis.userId, basis.evaluatedAt)
            val journeyBasis =
                run?.let { JourneyBasis.Run(it) }
                    ?: basis.measurement?.takeIf { it.valid }?.let { JourneyBasis.Measurement(it) }
            journeyBasis?.let {
                val hasDone = JourneyBasisRules.hasDoneFixedValue(basis.runs, basis.userId, journeyProfile, basis.evaluatedAt, config)
                journeyRules.goalChangeJourney(it, hasDoneFixedValue = hasDone, target = journeyTarget)
            }
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: ArithmeticException) {
            null
        }

    /**
     * 넣은 최종 목표가 이번 여정에서 닿지 않아 저장 전에 닿는 목표를 골라야 하는지. 늘리기·줄이기에서 최종 목표가
     * 닿을 수 있는 가장 어려운 값([JourneyPreview.reachableGoal])보다 어렵고 여정 목표가 최종 목표와 다를 때다.
     * 버티기는 중간 목표를 여정에만 두고 프로필은 바꾸지 않으므로 고르지 않는다(004 FR-010).
     */
    fun needsPick(preview: JourneyPreview): Boolean {
        if (preview.kind == JourneyKind.HOLD || !preview.showsGoalPicker) return false
        val final = preview.finalTarget ?: return false
        val reachable = preview.reachableGoal ?: return false
        return preview.journeyGoal != final && isHarder(preview.kind, final, reachable)
    }

    /**
     * 고른 여정 목표를 [preview]에 다시 검사한다. 후보나 범위 안이고 단위에 맞는 값이면 그 값, 아니면 null이다.
     * 늘리기·줄이기는 고른 값이 곧 프로필 최종 목표다(목표 하나로 합치기).
     */
    fun accept(
        preview: JourneyPreview,
        goal: Goal,
    ): Goal? =
        try {
            journeyRules.selectJourneyGoal(preview, goal).journeyGoal
        } catch (_: IllegalArgumentException) {
            null
        }

    /**
     * 직접 입력 글을 여정 목표로 바꾼다. 늘리기는 km(소수 첫째 자리까지), 줄이기는 분 정수다(004 다음 목표 정하기와 같은 읽기).
     * 0 이하이거나 단위보다 잘게 넣었거나 숫자가 아니면 null이다. 범위 검사는 [accept]가 한다.
     */
    fun directGoal(
        preview: JourneyPreview,
        text: String,
    ): Goal? {
        val number = text.trim().toBigDecimalOrNull()?.takeIf { it.signum() > 0 } ?: return null
        return when (preview.goalInputRange?.unit ?: unitOf(preview.kind)) {
            JourneyGoalUnit.TENTH_KM -> {
                number.takeIf { it.stripTrailingZeros().scale() <= 1 }?.let {
                    Goal(Axis.DURATION, durationMs = preview.fixedDurationMs, distanceMeters = it.movePointRight(3).toDouble())
                }
            }

            JourneyGoalUnit.MINUTE -> {
                number.takeIf { it.stripTrailingZeros().scale() <= 0 }?.let {
                    Goal(Axis.DISTANCE, distanceMeters = preview.targetDistanceMeters, targetTimeMs = it.toLong() * MINUTE_MS)
                }
            }
        }
    }

    private fun unitOf(kind: JourneyKind): JourneyGoalUnit =
        if (kind == JourneyKind.EXTEND) JourneyGoalUnit.TENTH_KM else JourneyGoalUnit.MINUTE

    private fun isHarder(
        kind: JourneyKind,
        goal: Goal,
        than: Goal,
    ): Boolean =
        when (kind) {
            JourneyKind.EXTEND -> (goal.distanceMeters ?: 0.0) > (than.distanceMeters ?: 0.0) + config.tolerance
            JourneyKind.REDUCE -> (goal.targetTimeMs ?: Long.MAX_VALUE) < (than.targetTimeMs ?: Long.MAX_VALUE)
            JourneyKind.HOLD -> false
        }

    private companion object {
        const val MINUTE_MS = 60_000L
    }
}
