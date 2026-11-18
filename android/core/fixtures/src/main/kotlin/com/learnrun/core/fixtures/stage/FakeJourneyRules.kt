package com.learnrun.core.fixtures.stage

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.stage.JourneyBasis
import com.learnrun.core.domain.stage.JourneyGoalRange
import com.learnrun.core.domain.stage.JourneyGoalUnit
import com.learnrun.core.domain.stage.JourneyPreview
import com.learnrun.core.domain.stage.JourneyRules
import com.learnrun.core.domain.stage.ProfileStageTarget
import com.learnrun.core.domain.stage.model.StageLadder

/**
 * 003·004 화면 테스트용 [JourneyRules] 대역. VDOT·0.9·세계 기록을 계산하지 않고 정해 둔 값을 돌려준다.
 * [preview]를 넣으면 여정 계산 함수가 모두 그 값을 돌려주고, 비우면 목표 축에 맞춘 고정 미리보기를 만든다.
 * 실제 수치는 004 `DefaultJourneyRules`의 golden case가 검증한다.
 */
class FakeJourneyRules(
    var preview: JourneyPreview? = null,
    var vdotValue: Double? = null,
) : JourneyRules {
    data class FirstJourneyCall(
        val measurement: MeasurementResult,
        val target: ProfileStageTarget,
    )

    val firstJourneyCalls = mutableListOf<FirstJourneyCall>()
    val nextJourneyCalls = mutableListOf<Triple<StageLadder, RunRecord, ProfileStageTarget>>()
    val goalChangeCalls = mutableListOf<Triple<JourneyBasis, Boolean, ProfileStageTarget>>()

    override val ruleVersion: String = RULE_VERSION

    // 이동 속도(m/min)를 점수로 쓴다. 실제 VDOT 식이 아니다.
    override fun vdot(
        distanceMeters: Double,
        durationMs: Long,
    ): Double = vdotValue ?: (distanceMeters / (durationMs / 60_000.0))

    override fun firstJourney(
        measurement: MeasurementResult,
        target: ProfileStageTarget,
    ): JourneyPreview {
        firstJourneyCalls += FirstJourneyCall(measurement, target)
        return preview ?: defaultPreview(target)
    }

    override fun nextJourney(
        previous: StageLadder,
        clearedRun: RunRecord,
        target: ProfileStageTarget,
    ): JourneyPreview {
        nextJourneyCalls += Triple(previous, clearedRun, target)
        return preview ?: defaultPreview(target)
    }

    override fun goalChangeJourney(
        basis: JourneyBasis,
        hasDoneFixedValue: Boolean,
        target: ProfileStageTarget,
    ): JourneyPreview {
        goalChangeCalls += Triple(basis, hasDoneFixedValue, target)
        return preview ?: defaultPreview(target)
    }

    override fun fromFirstStage(
        kind: JourneyKind,
        firstStageGoal: Goal,
        firstPaceRange: PaceRange,
        target: ProfileStageTarget,
    ): JourneyPreview =
        preview ?: defaultPreview(target).copy(kind = kind, firstStageGoal = firstStageGoal, firstPaceRange = firstPaceRange)

    // 고른 값을 범위 검사 없이 여정 목표로 쓴다. 범위 검사는 DefaultJourneyRules 테스트가 맡는다.
    // 늘리기·줄이기는 실제 규칙처럼 고른 값을 최종 목표로도 둔다(목표 하나로 합치기).
    override fun selectJourneyGoal(
        preview: JourneyPreview,
        journeyGoal: Goal?,
    ): JourneyPreview {
        val goal = journeyGoal ?: preview.defaultIntermediate ?: return preview
        return preview.copy(
            journeyGoal = goal,
            finalTarget = if (preview.kind == JourneyKind.HOLD) preview.finalTarget else goal,
        )
    }

    override fun recommendedFinalTarget(
        vdot: Double,
        target: ProfileStageTarget,
    ): Goal = defaultPreview(target).journeyGoal

    // 범위를 자르지 않고 그대로 돌려준다. 체중 목표만 여정 대상이 아니다.
    override fun clampToLimits(goal: Goal): Goal? = goal.takeIf { it.axis != Axis.WEIGHT }

    /**
     * 시간 고정은 늘리기 3km → 4km, 거리 고정은 줄이기 30분 → 25분, 10단계로 고정한 미리보기다.
     * 실제 규칙처럼 마지막 값을 후보 하나·기본값·닿을 수 있는 값으로 두고, 직접 입력 범위는 늘리기 3.1~4km, 줄이기 29~25분이다.
     */
    fun defaultPreview(target: ProfileStageTarget): JourneyPreview =
        if (target.axis == Axis.DURATION) {
            val fixed = target.goal?.durationMs ?: DEFAULT_DURATION_MS
            preview(
                kind = JourneyKind.EXTEND,
                axis = Axis.DURATION,
                fixedDurationMs = fixed,
                targetDistanceMeters = null,
                first = Goal(Axis.DURATION, durationMs = fixed, distanceMeters = 3_000.0),
                last = Goal(Axis.DURATION, durationMs = fixed, distanceMeters = 4_000.0),
                easiest = Goal(Axis.DURATION, durationMs = fixed, distanceMeters = 3_100.0),
                unit = JourneyGoalUnit.TENTH_KM,
            )
        } else {
            val fixed = target.goal?.distanceMeters ?: target.targetDistanceMeters ?: DEFAULT_DISTANCE_METERS
            preview(
                kind = JourneyKind.REDUCE,
                axis = Axis.DISTANCE,
                fixedDurationMs = null,
                targetDistanceMeters = fixed,
                first = Goal(Axis.DISTANCE, distanceMeters = fixed, targetTimeMs = 1_800_000),
                last = Goal(Axis.DISTANCE, distanceMeters = fixed, targetTimeMs = 1_500_000),
                easiest = Goal(Axis.DISTANCE, distanceMeters = fixed, targetTimeMs = 1_740_000),
                unit = JourneyGoalUnit.MINUTE,
            )
        }

    private fun preview(
        kind: JourneyKind,
        axis: Axis,
        fixedDurationMs: Long?,
        targetDistanceMeters: Double?,
        first: Goal,
        last: Goal,
        easiest: Goal,
        unit: JourneyGoalUnit,
    ): JourneyPreview =
        JourneyPreview(
            kind = kind,
            axis = axis,
            fixedDurationMs = fixedDurationMs,
            targetDistanceMeters = targetDistanceMeters,
            finalTarget = last,
            firstStageGoal = first,
            firstPaceRange = PaceRange(345.0, 375.0),
            journeyGoal = last,
            maxStageNumber = DEFAULT_STAGES,
            startVdot = 30.0,
            firstGap = 0.5,
            holdReason = null,
            reachableGoal = last,
            intermediateOptions = listOf(last),
            defaultIntermediate = last,
            recommendedFinalTarget = null,
            ruleVersion = RULE_VERSION,
            goalInputRange = JourneyGoalRange(easiest, last, unit),
        )

    companion object {
        const val RULE_VERSION = "fake-journey-1"
        const val DEFAULT_DURATION_MS = 1_800_000L
        const val DEFAULT_DISTANCE_METERS = 5_000.0
        const val DEFAULT_STAGES = 10
    }
}
