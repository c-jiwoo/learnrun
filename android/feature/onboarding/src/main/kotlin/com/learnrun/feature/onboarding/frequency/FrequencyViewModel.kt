package com.learnrun.feature.onboarding.frequency

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.onboarding.DefaultRecommender
import com.learnrun.core.domain.onboarding.OnboardingRepository
import com.learnrun.core.domain.onboarding.OnboardingRules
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

/** 주간 빈도 화면 상태. 범위(2~5회) 끝에서는 −/+를 누를 수 없다(FR-014). */
data class FrequencyUiState(
    val loaded: Boolean = false,
    val count: Int = OnboardingRules.WEEKLY_FREQUENCY.first,
    val recommended: Int = OnboardingRules.WEEKLY_FREQUENCY.first,
    val saving: Boolean = false,
    val saveFailed: Boolean = false,
) {
    val canDecrease: Boolean get() = loaded && count > OnboardingRules.WEEKLY_FREQUENCY.first
    val canIncrease: Boolean get() = loaded && count < OnboardingRules.WEEKLY_FREQUENCY.last
}

/**
 * 온보딩 WEEKLY_FREQUENCY 단계(T050, research R3). 아직 이 단계를 저장하지 않았으면 경험별 추천값(NEW·PAST 2, CURRENT 3)으로 시작하고,
 * 저장했으면 프로필 값을 보여 준다. 달리기 요일이나 알림 요일은 정하지 않는다(US3 AS4).
 */
@HiltViewModel
class FrequencyViewModel
    @Inject
    constructor(
        private val onboarding: OnboardingRepository,
        private val profiles: ProfileRepository,
    ) : ViewModel() {
        private val _state = MutableStateFlow(FrequencyUiState())
        val state: StateFlow<FrequencyUiState> = _state.asStateFlow()

        private val saved = Channel<OnboardingStep>(Channel.BUFFERED)
        val savedSteps: Flow<OnboardingStep> = saved.receiveAsFlow()

        init {
            viewModelScope.launch {
                val profile = profiles.observe().first()
                val progress = onboarding.observe().first()
                val recommended = DefaultRecommender.recommend(profile.experience ?: Experience.NEW).weeklyFrequency
                val frequencySaved = progress.lastSavedStep?.let { it >= OnboardingStep.WEEKLY_FREQUENCY } == true
                val count = profile.weeklyFrequency?.takeIf { frequencySaved } ?: recommended
                _state.value = FrequencyUiState(loaded = true, count = count, recommended = recommended)
            }
        }

        fun decrease() {
            if (_state.value.canDecrease) _state.update { it.copy(count = it.count - 1, saveFailed = false) }
        }

        fun increase() {
            if (_state.value.canIncrease) _state.update { it.copy(count = it.count + 1, saveFailed = false) }
        }

        fun submit() {
            val current = _state.value
            if (!current.loaded || current.saving) return
            _state.update { it.copy(saving = true, saveFailed = false) }
            viewModelScope.launch {
                val result = onboarding.saveStep(OnboardingStepInput.WeeklyFrequencyAnswer(current.count, current.recommended))
                _state.update { it.copy(saving = false, saveFailed = result is DomainResult.Failure) }
                if (result is DomainResult.Success) saved.send(OnboardingStep.WEEKLY_FREQUENCY)
            }
        }
    }
