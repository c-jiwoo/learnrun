package com.learnrun.feature.engagement.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.port.FeedbackRepository
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.domain.port.PlacementCandidate
import com.learnrun.core.domain.port.ReportSections
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** 1단계 시트 배치 요약에 그릴 값. */
data class PlacementSummaryCardState(
    val runId: RunId,
    val sections: ReportSections,
)

/**
 * 018 US8 1단계 시트 배치 요약(FR-047). 가장 최근 유효한 첫 측정 run의 피드백이 배치 요약으로 생성됐고 기록 유지·기록 도전 run이 아직 없을 때만 낸다.

 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PlacementSummaryViewModel
    @Inject
    constructor(
        private val feedback: FeedbackRepository,
    ) : ViewModel() {
        val card: StateFlow<PlacementSummaryCardState?> =
            feedback
                .observePlacementCandidate()
                .flatMapLatest { candidate ->
                    if (candidate == null || candidate.stageRunSaved) flowOf(null) else watch(candidate)
                }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

        private fun watch(candidate: PlacementCandidate) = feedback.observe(candidate.runId).map { view -> placementCard(candidate, view) }

        internal companion object {
            const val STOP_TIMEOUT_MS = 5_000L
        }
    }

/** 요약을 보일지 정한다(018 FR-047). 생성됨이 아니거나 배치 요약이 아니면 보이지 않는다. */
internal fun placementCard(
    candidate: PlacementCandidate?,
    view: FeedbackView,
): PlacementSummaryCardState? {
    if (candidate == null || candidate.stageRunSaved) return null
    val ready = view as? FeedbackView.Ready ?: return null
    val sections = ready.sections?.takeIf { ready.placement } ?: return null
    return PlacementSummaryCardState(candidate.runId, sections)
}
