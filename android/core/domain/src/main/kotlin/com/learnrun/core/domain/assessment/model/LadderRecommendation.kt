package com.learnrun.core.domain.assessment.model

import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.JourneyKind

/**
 * 첫 여정·새 여정 제안(data-model 5절, FR-012~013·024). 004 `JourneyPreview`를 그대로 옮기고 [reason]만 003이 붙인다.
 * 체감 강도 보정 값과 시작 강도별 값은 없다(2026-11-06).
 *
 * - [fixedValue]는 여정 고정값(DURATION은 시간, DISTANCE는 거리), [finalTarget]은 범위로 자른 최종 목표다. 비었으면 null이다.
 *   004가 "시작" 때 같은 여정을 다시 풀 수 있게 추천 기록의 목표로 남긴다.
 * - [intermediateOptions]는 30단계로 최종 목표에 못 닿을 때만 차 있고 쉬운 값부터 어려운 값 순서다. [defaultIntermediate]는 가장 어려운 값이다.
 */
data class LadderRecommendation(
    val kind: JourneyKind,
    val fixedValue: Goal,
    val finalTarget: Goal?,
    val firstGoal: Goal,
    val reason: String,
    val pace: PaceRange,
    val intermediateOptions: List<Goal> = emptyList(),
    val defaultIntermediate: Goal? = null,
)
