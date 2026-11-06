package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.ContinuousSegment
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.stage.model.StageLadder

/**
 * 여정 1단계·종류·여정 목표·단계 수 계산(004 stage-interfaces §5, FR-008·010·036·039·042).
 * 004가 선언·구현하고 003 측정 결과 화면과 004 다음 목표 정하기는 결과를 보여 주기만 한다. 003 테스트는 `FakeJourneyRules`를 쓴다.
 * 이전 `LadderRules`는 003이 옮겨 갈 때까지 남겨 둔다.
 *
 * 입력이 규칙에 맞지 않으면 [JourneyValidationException]을 던진다(계약의 `Validation`).
 */
interface JourneyRules {
    val ruleVersion: String

    /** research §13 Daniels–Gilbert VDOT. 003 `ExpectedRecord`·002 목표 입력 검사도 이 값을 읽는다. */
    fun vdot(
        distanceMeters: Double,
        durationMs: Long,
    ): Double

    /**
     * 첫 여정(FR-008·036). 측정 VDOT로 고정값 예상 기록을 구해 시간 고정은 × 0.9(10m 내림), 거리 고정은 ÷ 0.9(1초 올림)를
     * 1단계로 쓰고, 1단계 페이스가 걷기 기준보다 느리거나 처음 달려요 측정이면 버티기로 시작한다.
     * 처음 달려요는 [longestContinuous](003이 측정 run에서 다시 구한 가장 긴 연속 구간)가 있어야 한다.
     */
    fun firstJourney(
        measurement: MeasurementResult,
        target: ProfileStageTarget,
        longestContinuous: ContinuousSegment? = null,
    ): JourneyPreview

    /**
     * 다음 목표 정하기(FR-039). [clearedRun]은 [previous] 마지막 단계를 깬 run이다. 같은 고정값이면 깬 실제 값을,
     * 다른 고정값이면 그 기록의 VDOT 환산값을 0.9 없이 1단계로 쓴다. 버티기를 끝냈으면 프로필 고정값의 늘리기·줄이기다.
     */
    fun nextJourney(
        previous: StageLadder,
        clearedRun: RunRecord,
        target: ProfileStageTarget,
    ): JourneyPreview

    /**
     * 여정 도중 목표 변경(FR-042). 새 고정값을 쉬지 않고 달려 본 기록이 있으면([hasDoneFixedValue]) VDOT 환산값을 그대로,
     * 없으면 첫 여정 규칙(0.9와 버티기 조건)을 쓴다.
     */
    fun goalChangeJourney(
        basis: JourneyBasis,
        hasDoneFixedValue: Boolean,
        target: ProfileStageTarget,
    ): JourneyPreview

    /**
     * 이미 정한 1단계로 여정을 다시 푼다. 첫 측정 "시작" 확정(`createInitialLadder`)은 측정 값 대신 예약에 남은
     * [JourneyRules.firstJourney] 결과(1단계 목표·페이스·여정 종류)만 받으므로, 같은 칸 규칙·중간 목표 범위로 다시 계산해 검사한다.
     * 1단계가 고정값·FR-010 범위와 맞지 않으면 Validation이다.
     */
    fun fromFirstStage(
        kind: JourneyKind,
        firstStageGoal: Goal,
        firstPaceRange: PaceRange,
        target: ProfileStageTarget,
    ): JourneyPreview

    /**
     * 사용자가 고른 여정 목표를 [preview]에 다시 검사해 적용한다(FR-010). 중간 목표가 필요하면 1단계보다 어렵고
     * [JourneyPreview.reachableGoal]보다 어렵지 않은 값이어야 하며 그 값으로 칸을 다시 푼다. 중간 목표가 필요 없으면 null이나
     * 미리보기의 여정 목표만 받는다. 비었거나 범위 밖이거나 다른 값이면 Validation이다.
     */
    fun selectJourneyGoal(
        preview: JourneyPreview,
        journeyGoal: Goal?,
    ): JourneyPreview

    /** 최종 목표를 비웠을 때 보여 줄 추천값. [vdot]의 고정값 예상 기록(시간 고정 10m 내림, 거리 고정 1초 올림)이다. */
    fun recommendedFinalTarget(
        vdot: Double,
        target: ProfileStageTarget,
    ): Goal

    /**
     * FR-010 범위로 자른다. 고정 시간 1~120분, 고정 거리 100m~42.195km, 목표 거리·목표 기록은 세계 기록 기준보다 쉬운 쪽 끝 값.
     * 달리기 여정 목표가 아니어서 범위 안 값이 없으면 null이다.
     */
    fun clampToLimits(goal: Goal): Goal?
}

/** [JourneyRules.firstJourney]에서 걷기 속도 때문에 버티기가 됐는지, 처음 달려요 측정이라 버티기가 됐는지. */
enum class HoldReason {
    WALKING_PACE,
    WALK_RUN,
}

/** 목표 변경 여정의 근거 기록(research §9). 가장 최근 통과한 기록 도전 run 또는 마지막 적용 측정이다. */
sealed interface JourneyBasis {
    data class Run(
        val run: RunRecord,
    ) : JourneyBasis

    data class Measurement(
        val measurement: MeasurementResult,
        val longestContinuous: ContinuousSegment? = null,
    ) : JourneyBasis
}

/**
 * 003 측정 결과 화면과 004 다음 목표 정하기가 함께 쓰는 여정 미리보기(stage-interfaces §5).
 *
 * - [journeyGoal]·[maxStageNumber]·[firstGap]은 실제로 만들 여정 값이다. 중간 목표가 필요하면 [defaultIntermediate]로 푼 값이다.
 * - 30단계로 여정 목표에 닿으면 [reachableGoal]은 null, [intermediateOptions]는 비어 있어 화면이 선택 UI를 보여 주지 않는다.
 * - [intermediateOptions]는 쉬운 값에서 어려운 값 순서이고 [defaultIntermediate]는 그중 가장 어려운(마지막) 값이다.
 */
data class JourneyPreview(
    val kind: JourneyKind,
    val axis: Axis,
    // DURATION 여정의 고정 시간. DISTANCE 여정의 고정 거리는 targetDistanceMeters다.
    val fixedDurationMs: Long?,
    val targetDistanceMeters: Double?,
    // 프로필 최종 목표를 FR-010 범위로 자른 값. 비었으면 null이다.
    val finalTarget: Goal?,
    val firstStageGoal: Goal,
    val firstPaceRange: PaceRange,
    val journeyGoal: Goal,
    val maxStageNumber: Int,
    val startVdot: Double?,
    val firstGap: Double,
    val holdReason: HoldReason?,
    val reachableGoal: Goal?,
    val intermediateOptions: List<Goal>,
    val defaultIntermediate: Goal?,
    // 최종 목표가 비었을 때 보여 주는 추천값(FR-035). 버티기나 최종 목표가 있으면 null이다.
    val recommendedFinalTarget: Goal?,
    val ruleVersion: String,
) {
    val intermediateGoal: Boolean
        get() = intermediateOptions.isNotEmpty()

    /** 여정 고정값 목표. DURATION은 시간, DISTANCE는 거리만 담는다. */
    val fixedGoal: Goal
        get() =
            if (axis == Axis.DURATION) {
                Goal(Axis.DURATION, durationMs = fixedDurationMs)
            } else {
                Goal(Axis.DISTANCE, distanceMeters = targetDistanceMeters)
            }

    /** [LadderCalculator.stepAt]에 넘기는 계산 값. */
    val plan: JourneyLadderPlan
        get() =
            JourneyLadderPlan(
                kind = kind,
                axis = axis,
                fixedDurationMs = fixedDurationMs,
                targetDistanceMeters = targetDistanceMeters,
                firstStageGoal = firstStageGoal,
                journeyGoal = journeyGoal,
                startVdot = startVdot,
                firstGap = firstGap,
                maxStageNumber = maxStageNumber,
                firstPaceRange = firstPaceRange,
                ruleVersion = ruleVersion,
            )
}

/** 여정 규칙 입력이 맞지 않는다. 저장소는 [error]를 그대로 `DomainResult.Failure`로 돌려준다. */
class JourneyValidationException(
    val error: DomainError.Validation,
) : IllegalArgumentException("Journey rule violation: ${error.code} ${error.field}") {
    constructor(code: String, field: String) : this(DomainError.Validation(code, field))
}
