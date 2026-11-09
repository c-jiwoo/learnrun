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
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface LadderRecommendUiState {
    data object Loading : LadderRecommendUiState

    // 추천 기록이 없거나 이미 답한·취소된 제안이다.
    data object Unavailable : LadderRecommendUiState

    /**
     * 여정 종류·1단계 목표·이유·목표 페이스 범위(FR-013)와 "시작" 하나(FR-015).
     * [intermediateOptions]가 있으면 중간 목표를 고르고, 기본은 가장 어려운 값이다(FR-024).
     * [reassessment]면 새 여정 제안이고 [applyAxis]·[applyGoal]을 함께 보여 준다(FR-019).
     */
    data class Ready(
        val kind: JourneyKind?,
        val firstGoal: Goal,
        val reason: String,
        val pace: PaceRange,
        val intermediateOptions: List<Goal>,
        val selectedIntermediate: Goal?,
        // 중간 목표를 고를 때 보여 주는 최종 목표(범위로 자른 값, 없으면 고정값).
        val finalGoal: Goal?,
        val reassessment: Boolean,
        val applyAxis: Axis,
        val applyGoal: Goal?,
        val choosing: Boolean,
        val failed: Boolean = false,
    ) : LadderRecommendUiState
}

/** 첫 여정 화면(US2 AS2·AS8~AS10). "시작"하면 [done]이 true가 되고 화면이 스테이지 홈으로 돌아간다. */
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
                // 시작한 뒤에는 상태가 바뀌어도 화면을 바꾸지 않는다. 곧 [done]으로 떠난다.
                if (mutableDone.value) return@collect
                val previous = mutableState.value as? LadderRecommendUiState.Ready
                mutableState.value = proposal?.toUiState(previous?.selectedIntermediate) ?: LadderRecommendUiState.Unavailable
            }
        }
    }

    /** 중간 목표 후보 중 하나를 고른다. 후보에 없는 값은 무시한다. */
    fun onSelectIntermediate(goal: Goal) {
        mutableState.update { current ->
            if (current is LadderRecommendUiState.Ready && goal in current.intermediateOptions) {
                current.copy(selectedIntermediate = goal)
            } else {
                current
            }
        }
    }

    /** 재측정 새 여정 제안에서 "지금 여정 계속". 제안만 닫고 스테이지는 그대로다(FR-019). */
    fun onKeepCurrent() {
        val current = mutableState.value as? LadderRecommendUiState.Ready ?: return
        if (current.choosing || !current.reassessment) return
        mutableState.value = current.copy(choosing = true, failed = false)
        viewModelScope.launch {
            when (repository.dismiss(reservationId)) {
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

    fun onStart() {
        val current = mutableState.value as? LadderRecommendUiState.Ready ?: return
        if (current.choosing) return
        mutableState.value = current.copy(choosing = true, failed = false)
        viewModelScope.launch {
            when (repository.start(reservationId, current.selectedIntermediate)) {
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

    private fun LadderProposal.toUiState(keptSelection: Goal?): LadderRecommendUiState {
        if (reservation.status != LadderReservationStatus.AWAITING_SELECTION) return LadderRecommendUiState.Unavailable
        val options = recommendation?.intermediateOptions.orEmpty()
        return LadderRecommendUiState.Ready(
            kind = reservation.journeyKind,
            firstGoal = reservation.recommendedFirstGoal,
            reason = reservation.reason,
            pace = reservation.recommendedPace,
            intermediateOptions = options,
            // 다시 그려도 사용자가 고른 값을 지키고, 처음에는 가장 어려운 값을 골라 둔다.
            selectedIntermediate = keptSelection?.takeIf { it in options } ?: recommendation?.defaultIntermediate,
            finalGoal = recommendation?.let { it.finalTarget ?: it.fixedValue },
            reassessment = measurement.type == MeasurementType.REASSESSMENT,
            applyAxis = reservation.axis,
            applyGoal = reservation.goal,
            choosing = false,
        )
    }
}
