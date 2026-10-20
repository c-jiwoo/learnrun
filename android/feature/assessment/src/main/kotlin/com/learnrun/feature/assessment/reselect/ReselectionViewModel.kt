package com.learnrun.feature.assessment.reselect

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.assessment.AssessmentRepository
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.port.StageRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 재측정 교체 예약이 목표 변경으로 취소된 뒤의 재선택 안내(FR-020, US3 AS8).
 * "다시 고르기"를 누르면 가장 최근에 취소된 재측정 예약의 측정값과 지금 목표로 새 제안을 만들고 제안 화면으로 보낸다.
 */
class ReselectionViewModel(
    private val repository: AssessmentRepository,
    private val stages: StageRepository,
) : ViewModel() {
    private val mutableProposal = MutableStateFlow<Id?>(null)
    val proposal: StateFlow<Id?> = mutableProposal.asStateFlow()

    private val mutableFailed = MutableStateFlow(false)
    val failed: StateFlow<Boolean> = mutableFailed.asStateFlow()

    private var busy = false

    fun onReselect() {
        if (busy) return
        busy = true
        mutableFailed.value = false
        viewModelScope.launch {
            val cancelled = latestCancelledReplacement(stages.observeReservations().first())
            when (val renewed = cancelled?.let { repository.repropose(it.id) }) {
                is DomainResult.Success -> mutableProposal.value = renewed.value.id
                else -> mutableFailed.value = true
            }
            busy = false
        }
    }

    companion object {
        /**
         * 재선택 안내를 보여야 하는지. 004 `TodayRunPlan.reselectionRequired`가 생기기 전까지 쓰는 대역이다.
         * 가장 최근 재측정 예약(저장 순서)이 고른 뒤 취소된 것이면 true다. 다시 제안했거나 새로 고르면 그 예약이 최근이라 false가 된다.
         */
        fun reselectionRequired(reservations: List<LadderReservation>): Boolean {
            val latest = reservations.lastOrNull { it.boundary == ReservationBoundary.NEXT_STAGE_RUN } ?: return false
            return latest.status == LadderReservationStatus.CANCELLED && latest.selectedAt != null
        }

        /** 고른 뒤(선택 값이 있는 채로) 취소된 재측정 예약 중 가장 최근 것. 고르기 전에 취소된 대기 제안은 대상이 아니다. */
        fun latestCancelledReplacement(reservations: List<LadderReservation>): LadderReservation? =
            reservations
                .filter {
                    it.boundary == ReservationBoundary.NEXT_STAGE_RUN &&
                        it.status == LadderReservationStatus.CANCELLED &&
                        it.selectedAt != null
                }.maxByOrNull { it.selectedAt!! }
    }
}
