package com.learnrun.core.domain.assessment.model

import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PaceRange

/**
 * 1단계 추천(data-model 5절, FR-012~014). [firstGoal]은 체감 강도까지 반영한 "기본으로 시작" 목표,
 * [easierGoal]은 거기서 한 칸 더 쉽게 잡은 "조금 쉽게" 목표다.
 */
data class LadderRecommendation(
    val firstGoal: Goal,
    val reason: String,
    val pace: PaceRange,
    val easedByExertion: Boolean,
    val easierGoal: Goal,
)
