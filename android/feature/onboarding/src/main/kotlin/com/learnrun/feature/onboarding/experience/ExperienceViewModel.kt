package com.learnrun.feature.onboarding.experience

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.onboarding.OnboardingRepository
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.core.domain.onboarding.OnboardingStepInput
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

/**
 * 경험 화면 상태. [loaded] 전에는 저장된 경험을 모르므로 고르거나 넘어갈 수 없다.
 * [missing]은 고르지 않고 다음을 눌렀을 때(US1 AS5) 켜진다.
 */
data class ExperienceUiState(
    val loaded: Boolean = false,
    val experience: Experience? = null,
    val missing: Boolean = false,
    val saving: Boolean = false,
    val saveFailed: Boolean = false,
)

/**
 * 온보딩 EXPERIENCE 단계(T027). 저장은 [OnboardingRepository.saveStep]이 프로필과 진행 상태를 함께 쓴다.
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
                _state.update { it.copy(loaded = true, experience = experience) }
            }
        }

        fun selectExperience(experience: Experience) {
            if (!_state.value.loaded) return
            _state.update { it.copy(experience = experience, missing = false, saveFailed = false) }
        }

        fun submitExperience() {
            if (!_state.value.loaded) return
            val experience = _state.value.experience ?: return markMissing()
            save(OnboardingStepInput.ExperienceAnswer(experience))
        }

        private fun markMissing() {
            _state.update { it.copy(missing = true) }
        }

        private fun save(input: OnboardingStepInput) {
            if (_state.value.saving) return
            _state.update { it.copy(saving = true, saveFailed = false) }
            viewModelScope.launch {
                when (val result = onboarding.saveStep(input)) {
                    is DomainResult.Success -> {
                        _state.update { it.copy(saving = false) }
                        saved.send(input.step)
                    }

                    is DomainResult.Failure -> {
                        _state.update { it.copy(saving = false, saveFailed = true) }
                    }
                }
            }
        }
    }
