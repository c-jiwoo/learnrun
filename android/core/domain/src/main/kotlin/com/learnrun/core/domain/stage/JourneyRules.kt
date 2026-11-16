package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.RunRecord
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
     * 1단계로 쓰고, 1단계 페이스가 걷기 기준보다 느리면 버티기로 시작한다. 처음 달려요 측정도 같은 규칙이다(2026-11-09).
     */
    fun firstJourney(
        measurement: MeasurementResult,
        target: ProfileStageTarget,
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
     * 사용자가 고른 여정 목표를 [preview]에 다시 검사해 적용한다(FR-010, 2026-11-09).
     *
     * - 선택 UI가 없으면([JourneyPreview.showsGoalPicker]가 false) null이나 미리보기의 여정 목표만 받고, 다른 값은 MISMATCH다.
     * - 선택 UI가 있으면 null(→ [JourneyPreview.defaultIntermediate]), [JourneyPreview.intermediateOptions]의 값,
     *   [JourneyPreview.goalInputRange] 안이고 입력 단위(기록·시간 1분, 거리 0.1km)에 맞는 값을 받는다.
     *   여정 축·고정값과 모양이 다르면 MISMATCH, 범위 밖이거나 단위에 맞지 않으면 OUT_OF_RANGE다.
     * - 받은 값으로 칸을 다시 푼다. 늘리기·줄이기는 고른 값이 곧 최종 목표라(목표 하나로 합치기) [JourneyPreview.finalTarget]도
     *   그 값으로 바꾸고, 그래서 [JourneyPreview.intermediateGoal]은 false다. 버티기는 고정값을 그대로 둔다.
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
     * FR-010 범위로 자른다. 고정 시간 1~240분, 고정 거리 100m~42.195km, 목표 거리·목표 기록은 세계 기록 기준보다 쉬운 쪽 끝 값.
     * 달리기 여정 목표가 아니어서 범위 안 값이 없으면 null이다.
     */
    fun clampToLimits(goal: Goal): Goal?
}

/** [JourneyRules.firstJourney]에서 버티기가 된 이유. 2026-11-09부터 걷기 속도 하나다(처음 달려요 예외 삭제). */
enum class HoldReason {
    WALKING_PACE,
}

/** 목표 변경 여정의 근거 기록(research §9). 가장 최근 통과한 기록 도전 run 또는 마지막 적용 측정이다. */
sealed interface JourneyBasis {
    data class Run(
        val run: RunRecord,
    ) : JourneyBasis

    data class Measurement(
        val measurement: MeasurementResult,
    ) : JourneyBasis
}

/**
 * 003 측정 결과 화면과 004 다음 목표 정하기가 함께 쓰는 여정 미리보기(stage-interfaces §5).
 *
 * - [journeyGoal]·[maxStageNumber]·[firstGap]은 실제로 만들 여정 값이다. 선택 UI가 있으면 [defaultIntermediate]로 푼 값이다.
 * - 늘리기·줄이기(2026-11-09): 30단계로 닿는지와 관계없이 [intermediateOptions]에 후보 하나를 두고 [defaultIntermediate]도 그 값이다.
 *   최종 목표가 있고 1단계보다 어렵고 30단계로 닿으면 그 값(단위를 맞추지 않음), 아니면(못 닿거나 비었거나 1단계보다 쉬우면)
 *   [reachableGoal]이다. [reachableGoal]은 늘 있고, 닿을 수 있는 가장 어려운 값을 쉬운 쪽으로 입력 단위에 맞춘 값이다
 *   (기록은 1분 올림, 거리는 0.1km 내림). 맞춘 값이 1단계보다 어렵지 않으면 맞추지 않은 값을 그대로 쓴다.
 * - 버티기: 30단계로 고정값에 닿으면 [reachableGoal]·[defaultIntermediate]·[goalInputRange]는 null, [intermediateOptions]는 비어 있다.
 *   못 닿으면 범위 안 이정표를 쉬운 값부터 어려운 값 순서로 두고 [defaultIntermediate]는 가장 어려운(마지막) 값이다.
 * - [finalTarget]은 [JourneyRules.selectJourneyGoal] 전에는 프로필 최종 목표, 그 뒤 늘리기·줄이기에서는 고른 여정 목표다.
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
    // 여정 목표 직접 입력 범위(FR-010). 선택 UI가 없거나 범위 안에 단위에 맞는 값이 없으면 null이다.
    val goalInputRange: JourneyGoalRange? = null,
) {
    /** 여정 목표 선택 UI(후보 + 직접 입력)를 보여 줄지. 후보가 있으면 보여 준다. */
    val showsGoalPicker: Boolean
        get() = intermediateOptions.isNotEmpty()

    /**
     * 이 여정의 목표가 최종 목표와 다른 중간 목표인지. 사다리 `intermediateGoal`로 저장·동기화하는 값이다.
     * 버티기는 여정 목표가 고정값과 다르면, 늘리기·줄이기는 최종 목표가 있고 여정 목표와 다르면 true다.
     * 늘리기·줄이기는 [JourneyRules.selectJourneyGoal] 뒤 최종 목표가 여정 목표와 같아 늘 false다.
     */
    val intermediateGoal: Boolean
        get() =
            if (kind == JourneyKind.HOLD) {
                journeyGoal != fixedGoal
            } else {
                finalTarget != null && journeyGoal != finalTarget
            }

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

/**
 * 여정 목표 직접 입력 범위(FR-010, 2026-11-09). [easiest]부터 [hardest]까지(둘 다 포함) [unit] 단위에 맞는 값만 받는다.
 *
 * - [easiest]는 1단계보다 어려운 첫 단위 값이다. 줄이기는 1단계 기록보다 빠른 첫 정분, 늘리기·거리 버티기는 1단계 거리보다 긴
 *   첫 0.1km, 시간 버티기는 1단계 시간보다 긴 첫 정분이다.
 * - [hardest]는 닿을 수 있는 가장 어려운 값을 쉬운 쪽으로 단위에 맞춘 값이다(기록 1분 올림, 거리·시간 내림).
 * - 두 값의 모양은 여정 목표와 같다(늘리기는 고정 시간 + 거리, 줄이기는 고정 거리 + 기록, 버티기는 시간이나 거리 하나).
 */
data class JourneyGoalRange(
    val easiest: Goal,
    val hardest: Goal,
    val unit: JourneyGoalUnit,
)

/** 여정 목표 직접 입력 단위. 기록·시간은 1분, 거리는 0.1km다(002 온보딩 목표 입력과 같음). */
enum class JourneyGoalUnit {
    MINUTE,
    TENTH_KM,
}

/** 여정 규칙 입력이 맞지 않는다. 저장소는 [error]를 그대로 `DomainResult.Failure`로 돌려준다. */
class JourneyValidationException(
    val error: DomainError.Validation,
) : IllegalArgumentException("Journey rule violation: ${error.code} ${error.field}") {
    constructor(code: String, field: String) : this(DomainError.Validation(code, field))
}
