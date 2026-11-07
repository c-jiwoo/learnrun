package com.learnrun.core.domain.stage

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.LevelGuidance
import com.learnrun.core.domain.model.run.LevelGuidanceKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.stage.model.StageLadder

enum class ResultLevelKind {
    CAN_CLEAR_HIGHER,
    TRY_AGAIN,
    NONE,
}

/**
 * 수준을 정한 결과 값(FR-038). 시간 버티기는 최대 연속 이동 시간, 줄이기는 목표 거리 실측 기록을 [durationMs]에,
 * 거리 버티기는 쉬지 않고 이어 간 거리, 늘리기는 고정 시간 안 거리를 [distanceMeters]에 둔다.
 */
data class ResultLevelBasis(
    val durationMs: Long? = null,
    val distanceMeters: Double? = null,
)

/**
 * 결과 수준 안내(data-model §5 ResultLevelGuide). 004는 저장하지 않는다.
 * [levelStageNumber]는 [ResultLevelKind.CAN_CLEAR_HIGHER]일 때만 있고, [basis]는 결과 값이 없으면 null이다.
 */
data class ResultLevelGuide(
    val kind: ResultLevelKind,
    val levelStageNumber: Int?,
    val basis: ResultLevelBasis?,
) {
    /** 009가 report `recommendation.levelGuidance`로 저장할 001 값. [ResultLevelKind.NONE]이면 저장하지 않는다. */
    fun toLevelGuidance(): LevelGuidance? =
        when (kind) {
            ResultLevelKind.CAN_CLEAR_HIGHER -> LevelGuidance(LevelGuidanceKind.CAN_CLEAR_HIGHER, levelStageNumber)
            ResultLevelKind.TRY_AGAIN -> LevelGuidance(LevelGuidanceKind.TRY_AGAIN, null)
            ResultLevelKind.NONE -> null
        }
}

/**
 * 결과 수준 안내 계산(spec FR-038, research §14). 상태를 바꾸지 않는 순수 함수다.
 * 009가 report 확정 마지막 단계에서 004 판정·승급이 반영된 뒤의 [StageState]로 부른다.
 * 수준은 지금 여정 1..maxStageNumber 중 결과 값이 유지 목표를 채우는 가장 높은 단계이며 마지막 단계를 넘지 않는다.
 */
class ResultLevelRule(
    private val calculator: LadderCalculator = LadderCalculator(),
) {
    /**
     * [paceCriteriaMet]은 009 FR-003 기준(범위 안 시간 비율 70% + 깊이 가드) 통과 여부다. report에는 깊이 가드 결과가
     * 남지 않으므로 report를 확정하는 009가 넘긴다. 이 기준을 통과하지 못하면 안내하지 않고 009의 기존 추천을 쓴다.
     */
    fun evaluate(
        ladder: StageLadder,
        state: StageState,
        run: RunRecord,
        paceCriteriaMet: Boolean,
    ): ResultLevelGuide {
        val kind = ladder.kind
        if (!ladder.isJourney || kind == null || !sameJourney(ladder, state, run) || !paceCriteriaMet) return NONE
        val basis = basisOf(kind, ladder, run)
        val level =
            try {
                basis?.let { levelOf(ladder, kind, it) }
            } catch (_: IllegalArgumentException) {
                // 검증에 실패한 저장 여정으로 수준을 추정하지 않는다.
                return NONE
            }
        if (level != null && level > state.currentStageNumber) {
            return ResultLevelGuide(ResultLevelKind.CAN_CLEAR_HIGHER, level, basis)
        }
        return ResultLevelGuide(if (challengeFailed(run)) ResultLevelKind.TRY_AGAIN else ResultLevelKind.NONE, null, basis)
    }

    private fun sameJourney(
        ladder: StageLadder,
        state: StageState,
        run: RunRecord,
    ): Boolean =
        (run.kind == RunKind.CHALLENGE || run.kind == RunKind.MAINTENANCE) &&
            run.userId == ladder.userId && state.userId == ladder.userId &&
            state.journeyId == ladder.journeyId && run.start.journeyId == ladder.journeyId &&
            state.ladderId == ladder.id && run.start.ladderId == ladder.id

    // 판정이 확정되기 전 호출이면 report.passed로 실패를 본다.
    private fun challengeFailed(run: RunRecord): Boolean =
        run.kind == RunKind.CHALLENGE &&
            when (run.judgement.status) {
                JudgementStatus.FAILED -> true
                JudgementStatus.PENDING -> run.report?.passed != true
                else -> false
            }

    private fun basisOf(
        kind: JourneyKind,
        ladder: StageLadder,
        run: RunRecord,
    ): ResultLevelBasis? =
        when (kind) {
            JourneyKind.HOLD -> {
                if (ladder.axis == Axis.DURATION) {
                    run.tracking.maxContinuousMovingMs?.let { ResultLevelBasis(durationMs = it) }
                } else {
                    run.tracking.maxContinuousDistanceMeters?.let { ResultLevelBasis(distanceMeters = it) }
                }
            }

            JourneyKind.EXTEND -> {
                run.report
                    ?.fixedTimeDistanceMeasurement
                    ?.takeIf { it.fixedDurationMs == ladder.fixedDurationMs }
                    ?.let { ResultLevelBasis(distanceMeters = it.distanceMeters) }
            }

            JourneyKind.REDUCE -> {
                run.report
                    ?.targetDistanceMeasurement
                    ?.takeIf { it.targetDistanceMeters == ladder.targetDistanceMeters }
                    ?.let { ResultLevelBasis(durationMs = it.movingMs) }
            }
        }

    private fun levelOf(
        ladder: StageLadder,
        kind: JourneyKind,
        basis: ResultLevelBasis,
    ): Int? =
        (ladder.maxStageNumber downTo 1).firstOrNull { n ->
            val goal = calculator.stepAt(ladder, n)?.maintenanceGoal
            goal != null && meets(kind, goal, basis)
        }

    private fun meets(
        kind: JourneyKind,
        goal: Goal,
        basis: ResultLevelBasis,
    ): Boolean {
        val duration = basis.durationMs
        val distance = basis.distanceMeters
        return when (kind) {
            JourneyKind.HOLD -> {
                if (goal.axis == Axis.DURATION) {
                    duration != null && goal.durationMs != null && duration >= goal.durationMs
                } else {
                    distance != null && goal.distanceMeters != null && distance >= goal.distanceMeters
                }
            }

            JourneyKind.EXTEND -> {
                distance != null && goal.distanceMeters != null && distance >= goal.distanceMeters
            }

            JourneyKind.REDUCE -> {
                duration != null && goal.targetTimeMs != null && duration <= goal.targetTimeMs
            }
        }
    }

    private companion object {
        val NONE = ResultLevelGuide(ResultLevelKind.NONE, null, null)
    }
}
