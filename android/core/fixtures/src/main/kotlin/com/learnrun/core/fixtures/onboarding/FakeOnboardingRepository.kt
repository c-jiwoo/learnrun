package com.learnrun.core.fixtures.onboarding

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.flatMap
import com.learnrun.core.domain.common.map
import com.learnrun.core.domain.onboarding.OnboardingProgress
import com.learnrun.core.domain.onboarding.OnboardingRepository
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.core.domain.onboarding.OnboardingStepInput
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.ProfileRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import java.time.Instant

/**
 * 화면·ViewModel 테스트용 진행 상태 저장소. 받은 입력을 [saved]에 남기고, 프로필 값은 [profiles]에 patch한다.
 * 트랜잭션·outbox는 없다. Room 동작은 core:data OnboardingRepositoryImplTest가 본다.
 */
class FakeOnboardingRepository(
    private val profiles: ProfileRepository,
    initial: OnboardingProgress = OnboardingFixtures.interruptedAt(null).progress,
    private val now: () -> Instant = { OnboardingFixtures.STARTED_AT },
) : OnboardingRepository {
    private val progress = MutableStateFlow(initial)
    private val inputs = mutableListOf<OnboardingStepInput>()

    /** 다음 saveStep 한 번을 실패시킨다. */
    var failNext: DomainError? = null

    val saved: List<OnboardingStepInput> get() = inputs.toList()

    override fun observe(): Flow<OnboardingProgress> = progress.asStateFlow()

    override fun observeCompleted(): Flow<Boolean> = progress.map { it.isCompleted }

    override suspend fun saveStep(input: OnboardingStepInput): DomainResult<OnboardingProgress> {
        failNext?.let {
            failNext = null
            return DomainResult.Failure(it)
        }
        val answer = progress.value.runAnswerChoice
        // 경험을 바꿔 기존 답이 허용되지 않으면 답을 비운다(core:data 저장소와 같은 규칙).
        val clearAnswer = input is OnboardingStepInput.ExperienceAnswer && answer != null && !answer.isAllowedFor(input.experience)
        return patchFor(input, clearAnswer)
            .let { patch -> if (patch == null) DomainResult.Success(Unit) else profiles.patch(patch).map { } }
            .flatMap { progress.value.advance(input.step, now()) }
            .map { if (clearAnswer) it.copy(runAnswerChoice = null) else it }
            .map { saved ->
                inputs += input
                progress.value = saved
                saved
            }
    }

    override suspend fun complete(): DomainResult<Unit> =
        progress.value.advance(OnboardingStep.COMPLETED, now()).map { progress.value = it }

    private fun patchFor(
        input: OnboardingStepInput,
        clearAnswer: Boolean,
    ): ProfilePatch? =
        when (input) {
            is OnboardingStepInput.ExperienceAnswer -> {
                ProfilePatch(
                    experience = Patch.Set(input.experience),
                    continuousRunAnswerMinutes = if (clearAnswer) Patch.Set(null) else Patch.Keep,
                )
            }

            is OnboardingStepInput.RunAnswer -> {
                ProfilePatch(continuousRunAnswerMinutes = Patch.Set(input.choice.minutes))
            }

            is OnboardingStepInput.GoalAnswer -> {
                input.goal
            }

            is OnboardingStepInput.WeeklyFrequencyAnswer -> {
                ProfilePatch(weeklyFrequency = Patch.Set(input.count))
            }

            is OnboardingStepInput.ReminderAnswer -> {
                null
            }
        }
}
