package com.learnrun.core.domain.onboarding

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Id
import java.time.Instant

/**
 * 온보딩 진행 상태(data-model 2절). User 1:1이고 단계를 저장할 때마다 프로필 값과 같은 트랜잭션에서 바뀐다.
 * 동기화 메타데이터(revision·updatedAt·changeSeq)는 저장 계층이 붙인다.
 */
data class OnboardingProgress(
    val userId: Id,
    val lastSavedStep: OnboardingStep?,
    val startedAt: Instant,
    val lastSavedAt: Instant?,
    val completedAt: Instant?,
    val runAnswerChoice: RunAnswerChoice?,
    // SC-003 집계용. 목표·주간 빈도 단계를 저장할 때 추천값과 그대로 뒀는지 남긴다.
    val recommendedAxis: Axis?,
    val axisKeptDefault: Boolean?,
    val recommendedWeeklyFrequency: Int?,
    val weeklyFrequencyKeptDefault: Boolean?,
    val reminderOutcome: ReminderOutcome?,
) {
    val isCompleted: Boolean get() = completedAt != null

    /**
     * [step] 저장을 반영한다. 앞 단계를 다시 저장해도 lastSavedStep은 줄지 않고, COMPLETED 이후에는 바꾸지 않는다.
     * 단계 값(runAnswerChoice 등)은 호출하는 쪽이 같은 트랜잭션에서 채운다.
     */
    fun advance(
        step: OnboardingStep,
        at: Instant,
    ): DomainResult<OnboardingProgress> {
        if (isCompleted) return validationFailure(ValidationCodes.INVALID_TRANSITION, "lastSavedStep")
        val next = lastSavedStep?.let { maxOf(it, step) } ?: step
        return DomainResult.Success(
            copy(
                lastSavedStep = next,
                lastSavedAt = at,
                completedAt = if (next == OnboardingStep.COMPLETED) at else null,
            ),
        )
    }

    /**
     * 다시 들어왔을 때 보여 줄 단계. REMINDER까지 저장했으면 COMPLETED(완료 처리만 남음), 완료했으면 null이다.
     * 경험을 바꿔 맞춤 질문 답이 지워졌으면 lastSavedStep은 그대로 두고 맞춤 질문부터 다시 받는다.
     */
    fun resumeStep(): OnboardingStep? =
        when {
            isCompleted -> null
            lastSavedStep == null -> OnboardingStep.EXPERIENCE
            lastSavedStep >= OnboardingStep.RUN_ANSWER && runAnswerChoice == null -> OnboardingStep.RUN_ANSWER
            else -> OnboardingStep.entries[lastSavedStep.ordinal + 1]
        }

    companion object {
        /** 온보딩 첫 화면에 들어온 시각으로 시작한다(SC-001). */
        fun start(
            userId: Id,
            at: Instant,
        ): OnboardingProgress =
            OnboardingProgress(
                userId = userId,
                lastSavedStep = null,
                startedAt = at,
                lastSavedAt = null,
                completedAt = null,
                runAnswerChoice = null,
                recommendedAxis = null,
                axisKeptDefault = null,
                recommendedWeeklyFrequency = null,
                weeklyFrequencyKeptDefault = null,
                reminderOutcome = null,
            )
    }
}
