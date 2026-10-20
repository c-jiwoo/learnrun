package com.learnrun.feature.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.onboarding.OnboardingRepository
import com.learnrun.core.domain.onboarding.OnboardingStep
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** 이어 갈 단계. [Loading]이면 아직 진행 상태를 읽는 중이다. */
sealed interface ResumeTarget {
    data object Loading : ResumeTarget

    data class Step(
        val step: OnboardingStep,
    ) : ResumeTarget

    /** 이미 마쳤다. 온보딩을 다시 보여 주지 않는다(SC-006). */
    data object Completed : ResumeTarget
}

/** `onboarding/resume` 진입 때 lastSavedStep의 다음 단계를 정한다(002 data-model 2절). */
@HiltViewModel
class OnboardingResumeViewModel
    @Inject
    constructor(
        repository: OnboardingRepository,
    ) : ViewModel() {
        val target: StateFlow<ResumeTarget> =
            repository
                .observe()
                .map { progress -> progress.resumeStep()?.let { ResumeTarget.Step(it) } ?: ResumeTarget.Completed }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), ResumeTarget.Loading)

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
        }
    }
