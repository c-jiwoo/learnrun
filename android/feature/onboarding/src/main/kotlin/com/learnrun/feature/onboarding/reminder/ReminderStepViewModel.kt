package com.learnrun.feature.onboarding.reminder

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.errorOrNull
import com.learnrun.core.domain.onboarding.OnboardingRepository
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.core.domain.onboarding.OnboardingStepInput
import com.learnrun.core.domain.onboarding.ReminderOutcome
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ReminderStepUiState(
    val saving: Boolean = false,
    val failed: Boolean = false,
)

/**
 * 온보딩 REMINDER 단계(T051, research R11). 012 알림 안내가 끝나면 결과(ENABLED·SKIPPED)만 저장하고 완료 처리한다.
 * 알림 시간·요일·켜짐과 OS 알림 권한은 012가 다룬다. 완료 조건에서 빠진 값이 있으면 다시 눌러도 같으므로 그 값을 묻는 단계로 돌려보낸다.
 */
@HiltViewModel
class ReminderStepViewModel
    @Inject
    constructor(
        private val onboarding: OnboardingRepository,
    ) : ViewModel() {
        private val _state = MutableStateFlow(ReminderStepUiState())
        val state: StateFlow<ReminderStepUiState> = _state.asStateFlow()

        private val completedEvents = Channel<Unit>(Channel.BUFFERED)

        /** 완료를 저장하면 한 번 내보낸다. */
        val completed: Flow<Unit> = completedEvents.receiveAsFlow()

        private val missingSteps = Channel<OnboardingStep>(Channel.BUFFERED)

        /** 완료 조건 검사에서 빠진 값을 묻는 단계. */
        val backToStep: Flow<OnboardingStep> = missingSteps.receiveAsFlow()

        fun onDone() = finish(ReminderOutcome.ENABLED)

        fun onSkip() = finish(ReminderOutcome.SKIPPED)

        private fun finish(outcome: ReminderOutcome) {
            if (_state.value.saving) return
            _state.value = ReminderStepUiState(saving = true)
            viewModelScope.launch {
                val saved = onboarding.saveStep(OnboardingStepInput.ReminderAnswer(outcome))
                val result = if (saved is DomainResult.Success) onboarding.complete() else saved
                val missing = (result.errorOrNull() as? DomainError.Validation)?.field?.let(::stepFor)
                _state.value = ReminderStepUiState(failed = result is DomainResult.Failure && missing == null)
                when {
                    result is DomainResult.Success -> completedEvents.send(Unit)
                    missing != null -> missingSteps.send(missing)
                }
            }
        }

        companion object {
            /** `OnboardingRepositoryImpl.complete()`가 거절하며 알려 주는 field → 그 값을 묻는 단계. */
            fun stepFor(field: String): OnboardingStep? =
                when (field) {
                    "experience" -> OnboardingStep.EXPERIENCE
                    "continuousRunAnswerMinutes" -> OnboardingStep.RUN_ANSWER
                    "axis", "targetDistanceMeters", "currentWeightKg" -> OnboardingStep.GOAL
                    "weeklyFrequency" -> OnboardingStep.WEEKLY_FREQUENCY
                    else -> null
                }
        }
    }
