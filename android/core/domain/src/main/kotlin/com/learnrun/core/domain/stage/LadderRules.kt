package com.learnrun.core.domain.stage

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal

/**
 * 사다리 단계 사이 증가분과 축별 범위(004 FR-007·FR-010). 003이 interface만 선언하고 004가 구현한다.
 * 003은 수치를 복제하지 않고 이 interface로만 읽는다. 테스트는 core/fixtures의 FakeLadderRules를 쓴다.
 */
interface LadderRules {
    /** 한 칸 증가분. 시간·거리는 늘리는 쪽, 기록 줄이기는 목표 기록을 줄이는 쪽이 한 칸 어렵다. */
    fun increment(axis: Axis): GoalStep

    /** [goal]을 축별 범위 안으로 맞춘다. RECORD는 [targetDistanceMeters]가 목표 거리다. */
    fun clamp(
        axis: Axis,
        goal: Goal,
        targetDistanceMeters: Double?,
    ): Goal

    /** 다음 단계 목표. 최고 단계면 null(004 FR-010). */
    fun nextStageGoal(
        axis: Axis,
        goal: Goal,
        targetDistanceMeters: Double?,
    ): Goal?

    val ruleVersion: String
}

/** 한 칸 크기. DURATION·RECORD는 ms, DISTANCE는 m다. WEIGHT는 사다리 대상이 아니다. */
data class GoalStep(
    val axis: Axis,
    val amount: Long,
)
