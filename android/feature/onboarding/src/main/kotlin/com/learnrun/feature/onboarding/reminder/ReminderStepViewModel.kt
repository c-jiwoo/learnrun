package com.learnrun.feature.onboarding.reminder

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.onboarding.OnboardingRepository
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
 * 알림 시간·요일·켜짐과 OS 알림 권한은 012가 다룬다.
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

        fun onDone() = finish(ReminderOutcome.ENABLED)

        fun onSkip() = finish(ReminderOutcome.SKIPPED)

        private fun finish(outcome: ReminderOutcome) {
            if (_state.value.saving) return
            _state.value = ReminderStepUiState(saving = true)
            viewModelScope.launch {
                val saved = onboarding.saveStep(OnboardingStepInput.ReminderAnswer(outcome))
                val result = if (saved is DomainResult.Success) onboarding.complete() else saved
                _state.value = ReminderStepUiState(failed = result is DomainResult.Failure)
                if (result is DomainResult.Success) completedEvents.send(Unit)
            }
        }
    }
