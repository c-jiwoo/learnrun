package com.learnrun.core.domain.stage.model

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange

/**
 * SelectionPolicy가 해석한 이번 달리기 목표(004 data-model §4).
 * 유지·인터벌은 선택 단계 목표, 도전은 도전 대상 단계의 유지 목표와 그 단계 페이스를 쓴다.
 * 도전의 selectedStageNumber는 현재 단계이며 challengeStageNumber·challengeGoal은 도전에만 있다.
 * intervalStyle은 인터벌에만 있다. 출발 시 001 시작 조건으로 복사한 뒤에는 바꾸지 않는다(FR-030).
 */
data class ResolvedRunTarget(
    val kind: RunSlotKind,
    val axis: Axis,
    val targetDistanceMeters: Double?,
    val ladderId: Id,
    val currentStageNumber: Int,
    val selectedStageNumber: Int,
    val challengeStageNumber: Int?,
    val challengeGoal: Goal?,
    val goal: Goal,
    val paceRange: PaceRange,
    val intervalStyle: IntervalStyle?,
)
