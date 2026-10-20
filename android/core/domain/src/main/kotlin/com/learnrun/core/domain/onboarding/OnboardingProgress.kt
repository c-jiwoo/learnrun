package com.learnrun.core.domain.onboarding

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
