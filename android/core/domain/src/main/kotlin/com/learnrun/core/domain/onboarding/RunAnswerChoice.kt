package com.learnrun.core.domain.onboarding

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.Experience

/** 맞춤 질문 선택지 원문(research R2). 선언 순서가 화면 순서다. UNKNOWN("잘 모르겠어요")은 experience=NEW일 때만 고를 수 있다. */
enum class RunAnswerChoice {
    UNDER_5,
    FROM_5_TO_10,
    FROM_10_TO_20,
    FROM_20_TO_30,
    OVER_30,
    UNKNOWN,
    ;

    /** 001 프로필 continuousRunAnswerMinutes에 넣는 구간 하한(분). */
    val minutes: Int get() = OnboardingRules.RUN_ANSWER_MINUTES.getValue(this)

    fun isAllowedFor(experience: Experience): Boolean = this != UNKNOWN || experience == Experience.NEW

    /** 경험에 맞는 선택지면 저장할 분을, 아니면 RUN_ANSWER_INVALID를 돌려준다. 서버 PUT /me/onboarding도 같은 규칙이다. */
    fun toMinutes(experience: Experience): DomainResult<Int> =
        if (isAllowedFor(experience)) {
            DomainResult.Success(minutes)
        } else {
            validationFailure(RUN_ANSWER_INVALID, "runAnswerChoice")
        }

    companion object {
        /** contracts/onboarding-api.yaml GoalValidationCode. */
        const val RUN_ANSWER_INVALID = "RUN_ANSWER_INVALID"
    }
}

/** 맞춤 질문 화면에 보여 줄 선택지. */
fun runAnswerChoicesFor(experience: Experience): List<RunAnswerChoice> = RunAnswerChoice.entries.filter { it.isAllowedFor(experience) }
