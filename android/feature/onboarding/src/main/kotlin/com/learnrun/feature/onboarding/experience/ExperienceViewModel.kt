package com.learnrun.feature.onboarding.experience

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.onboarding.OnboardingRepository
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.core.domain.onboarding.OnboardingStepInput
import com.learnrun.core.domain.onboarding.RunAnswerChoice
import com.learnrun.core.domain.onboarding.runAnswerChoicesFor
import com.learnrun.core.domain.port.ProfileRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** 경험·맞춤 질문 화면 상태. [missing]은 고르지 않고 다음을 눌렀을 때 켜진다(US1 AS5). */
data class ExperienceUiState(
    val experience: Experience? = null,
    val runAnswer: RunAnswerChoice? = null,
    val missing: Boolean = false,
    val saving: Boolean = false,
    val saveFailed: Boolean = false,
) {
    /** "잘 모르겠어요"는 처음 달려요에만 보인다(FR-002). */
    val runAnswerChoices: List<RunAnswerChoice> get() = runAnswerChoicesFor(experience ?: Experience.NEW)
}

/**
 * 온보딩 EXPERIENCE·RUN_ANSWER 단계(T027). 저장은 [OnboardingRepository.saveStep]이 프로필과 진행 상태를 함께 쓴다.
 * 이미 저장한 값이 있으면 미리 고른 상태로 보여 준다(뒤로 돌아온 경우).
 */
@HiltViewModel
class ExperienceViewModel
    @Inject
    constructor(
        private val onboarding: OnboardingRepository,
        private val profiles: ProfileRepository,
    ) : ViewModel() {
        private val _state = MutableStateFlow(ExperienceUiState())
        val state: StateFlow<ExperienceUiState> = _state.asStateFlow()

        private val saved = Channel<OnboardingStep>(Channel.BUFFERED)

        /** 저장을 마친 단계. 화면이 받아 다음 단계로 넘긴다. */
        val savedSteps: Flow<OnboardingStep> = saved.receiveAsFlow()

        init {
            viewModelScope.launch {
                val experience = profiles.observe().first().experience
                val answer = onboarding.observe().first().runAnswerChoice
                // 불러오는 사이에 사용자가 먼저 고른 값은 덮어쓰지 않는다.
                _state.update {
                    it.copy(
                        experience = it.experience ?: experience,
                        runAnswer = it.runAnswer ?: answer?.takeIf { choice -> experience != null && choice.isAllowedFor(experience) },
                    )
                }
            }
        }

        fun selectExperience(experience: Experience) {
            _state.update {
                it.copy(
                    experience = experience,
                    runAnswer = it.runAnswer?.takeIf { answer -> answer.isAllowedFor(experience) },
                    missing = false,
                    saveFailed = false,
                )
            }
        }

        fun selectRunAnswer(choice: RunAnswerChoice) {
            _state.update { it.copy(runAnswer = choice, missing = false, saveFailed = false) }
        }

        fun submitExperience() {
            val experience = _state.value.experience ?: return markMissing()
            save(OnboardingStepInput.ExperienceAnswer(experience))
        }

        fun submitRunAnswer() {
            val answer = _state.value.runAnswer ?: return markMissing()
            save(OnboardingStepInput.RunAnswer(answer))
        }

        private fun markMissing() {
            _state.update { it.copy(missing = true) }
        }

        private fun save(input: OnboardingStepInput) {
            if (_state.value.saving) return
            _state.update { it.copy(saving = true, saveFailed = false) }
            viewModelScope.launch {
                val result = onboarding.saveStep(input)
                _state.update { it.copy(saving = false, saveFailed = result is DomainResult.Failure) }
                if (result is DomainResult.Success) saved.send(input.step)
            }
        }
    }
