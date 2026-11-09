package com.learnrun.core.domain.stage

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.JourneyKind

/**
 * stage-2.0.0 여정 계산 입력(FR-007·010). 1단계와 여정 목표는 `JourneyRules`가 정해 넘긴다.
 *
 * - EXTEND: `axis = DURATION`, [fixedDurationMs] 필수. 목표는 `Goal(DURATION, durationMs = 고정 시간, distanceMeters = 목표 거리)`.
 * - REDUCE: `axis = DISTANCE`, [targetDistanceMeters] 필수. 목표는 `Goal(DISTANCE, distanceMeters = 고정 거리, targetTimeMs = 목표 기록)`.
 * - HOLD: 축 고정값([fixedDurationMs] 또는 [targetDistanceMeters]) 필수. 목표는 쉬지 않고 채울 시간 또는 거리만 담는다.
 *
 * [journeyGoal]은 마지막 단계 목표다. HOLD는 고정값이나 중간 목표로 반드시 있고, EXTEND·REDUCE는 비우면 최종 목표 없음이다.
 */
data class JourneyLadderInput(
    val kind: JourneyKind,
    val axis: Axis,
    val fixedDurationMs: Long?,
    val targetDistanceMeters: Double?,
    val firstStageGoal: Goal,
    val journeyGoal: Goal?,
    val firstPaceRange: PaceRange,
)

/**
 * [LadderCalculator.create]가 푼 여정 단계 계산 값. `StageLadder`의 여정 필드(T105)와 이름이 같고 1:1로 옮긴다.
 * [journeyGoal]은 최종 목표가 비었을 때도 칸 규칙으로 만든 마지막 단계 값으로 채운다.
 */
data class JourneyLadderPlan(
    val kind: JourneyKind,
    val axis: Axis,
    val fixedDurationMs: Long?,
    val targetDistanceMeters: Double?,
    val firstStageGoal: Goal,
    val journeyGoal: Goal,
    // 1단계 목표(반올림 뒤)의 VDOT. HOLD는 null이다.
    val startVdot: Double?,
    // 첫 칸 크기. HOLD = 비율, EXTEND·REDUCE = VDOT 점수. 단계가 하나면 0이다.
    val firstGap: Double,
    val maxStageNumber: Int,
    val firstPaceRange: PaceRange,
    val ruleVersion: String,
)

/** 30단계와 첫 칸 상한으로도 여정 목표에 닿지 않는다. 호출 측은 FR-010 중간 목표를 고르게 한다. */
class JourneyGoalUnreachableException(
    message: String,
) : IllegalArgumentException(message)
