package com.learnrun.core.domain.onboarding

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience

/** 경험별 기본 추천(research R3). 화면은 아직 그 단계를 저장하지 않았을 때만 이 값으로 미리 고른다. */
data class Recommendation(
    val axis: Axis,
    val weeklyFrequency: Int,
)

object DefaultRecommender {
    fun recommend(experience: Experience): Recommendation =
        Recommendation(
            axis = OnboardingRules.DEFAULT_AXIS.getValue(experience),
            weeklyFrequency = OnboardingRules.DEFAULT_WEEKLY_FREQUENCY.getValue(experience),
        )
}
