package com.learnrun.feature.assessment.recommend

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.assessment.AssessmentRepository
import com.learnrun.core.domain.assessment.LadderProposal
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.ReservationBoundary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface LadderRecommendUiState {
    data object Loading : LadderRecommendUiState

    // 예약이 없거나 이미 고른·취소된 제안이다.
    data object Unavailable : LadderRecommendUiState

    /**
     * 1단계 목표·이유·목표 페이스 범위(FR-013)와 고를 수 있는 시작 강도.
     * [reassessment]면 "새로 짜기"·"지금 스테이지 유지"를 고르고 [applyAxis]·[applyGoal]을 함께 보여 준다(FR-019).
     */
    data class Ready(
        val firstGoal: Goal,
        val easierGoal: Goal,
        val reason: String,
        val pace: PaceRange,
        val reassessment: Boolean,
        val applyAxis: Axis,
        val applyGoal: Goal?,
        val choosing: Boolean,
        val failed: Boolean = false,
    ) : LadderRecommendUiState
}

/** 사다리 제안 화면(US2 AS2~AS5). 고르면 [done]이 true가 되고 화면이 스테이지 홈으로 돌아간다. */
class LadderRecommendViewModel(
    private val repository: AssessmentRepository,
    private val reservationId: Id,
) : ViewModel() {
    private val mutableState = MutableStateFlow<LadderRecommendUiState>(LadderRecommendUiState.Loading)
    val state: StateFlow<LadderRecommendUiState> = mutableState.asStateFlow()

    private val mutableDone = MutableStateFlow(false)
    val done: StateFlow<Boolean> = mutableDone.asStateFlow()

    init {
        viewModelScope.launch {
            repository.observeProposal(reservationId).collect { proposal ->
                // 고른 뒤에는 상태가 바뀌어도 화면을 바꾸지 않는다. 곧 [done]으로 떠난다.
                if (mutableDone.value) return@collect
                mutableState.value = proposal?.toUiState() ?: LadderRecommendUiState.Unavailable
            }
        }
    }

    fun onChoose(choice: LadderChoice) {
        val current = mutableState.value as? LadderRecommendUiState.Ready ?: return
        if (current.choosing) return
        mutableState.value = current.copy(choosing = true, failed = false)
        viewModelScope.launch {
            when (repository.choose(reservationId, choice)) {
                is DomainResult.Success -> {
                    mutableDone.value = true
                }

                is DomainResult.Failure -> {
                    mutableState.update {
                        (it as? LadderRecommendUiState.Ready)?.copy(choosing = false, failed = true)
                            ?: it
                    }
                }
            }
        }
    }

    private fun LadderProposal.toUiState(): LadderRecommendUiState {
        if (reservation.status != LadderReservationStatus.AWAITING_SELECTION) return LadderRecommendUiState.Unavailable
        return LadderRecommendUiState.Ready(
            firstGoal = reservation.recommendedFirstGoal,
            easierGoal = easierGoal,
            reason = reservation.reason,
            pace = reservation.recommendedPace,
            reassessment = reservation.boundary == ReservationBoundary.NEXT_STAGE_RUN,
            applyAxis = reservation.axis,
            applyGoal = reservation.goal,
            choosing = false,
        )
    }
}
