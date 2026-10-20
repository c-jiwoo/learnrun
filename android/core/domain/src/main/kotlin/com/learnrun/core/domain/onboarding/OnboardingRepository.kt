package com.learnrun.core.domain.onboarding

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.port.ProfilePatch
import kotlinx.coroutines.flow.Flow

/**
 * 온보딩 진행 상태와 단계 값 저장(contracts/android-interfaces.md).
 * 구현은 core/data에서 프로필 patch·진행 상태·outbox를 한 Room 트랜잭션으로 쓴다. feature 모듈은 트랜잭션을 열지 않는다.
 */
interface OnboardingRepository {
    fun observe(): Flow<OnboardingProgress>

    /** 완료 여부. 003·004·005가 미완료 사용자를 온보딩으로 돌려보낼 때 읽는다(FR-024). */
    fun observeCompleted(): Flow<Boolean>

    suspend fun saveStep(input: OnboardingStepInput): DomainResult<OnboardingProgress>

    /** 프로필 필수 값을 검사하고 COMPLETED로 바꾼다(data-model 2절 상태 전이). */
    suspend fun complete(): DomainResult<Unit>
}

/** 단계별 저장 값. [step]은 저장 뒤 lastSavedStep 후보다. */
sealed interface OnboardingStepInput {
    val step: OnboardingStep

    data class ExperienceAnswer(
        val experience: Experience,
    ) : OnboardingStepInput {
        override val step get() = OnboardingStep.EXPERIENCE
    }

    data class RunAnswer(
        val choice: RunAnswerChoice,
    ) : OnboardingStepInput {
        override val step get() = OnboardingStep.RUN_ANSWER
    }

    /**
     * [goal]은 축·목표 거리·목표 값 patch(research R4)다. WEIGHT면 [currentWeightKg]를 011 addManual(..., ONBOARDING)로 저장하고
     * 프로필 currentWeightKg는 직접 patch하지 않는다.
     */
    data class GoalAnswer(
        val axis: Axis,
        val goal: ProfilePatch,
        val currentWeightKg: Double?,
        val recommendedAxis: Axis,
    ) : OnboardingStepInput {
        override val step get() = OnboardingStep.GOAL
    }

    data class WeeklyFrequencyAnswer(
        val count: Int,
        val recommended: Int,
    ) : OnboardingStepInput {
        override val step get() = OnboardingStep.WEEKLY_FREQUENCY
    }

    /** 알림 설정 값은 012가 저장한다. 002는 결과만 남긴다(research R11). */
    data class ReminderAnswer(
        val outcome: ReminderOutcome,
    ) : OnboardingStepInput {
        override val step get() = OnboardingStep.REMINDER
    }
}
