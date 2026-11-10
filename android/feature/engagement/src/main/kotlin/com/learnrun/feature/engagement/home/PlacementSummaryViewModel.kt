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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** 홈 배치 요약 카드에 그릴 값. */
data class PlacementSummaryCardState(
    val runId: RunId,
    val sections: ReportSections,
)

/**
 * 018 US8 홈 배치 요약 카드(FR-047). 가장 최근 유효한 첫 측정 run의 피드백이 배치 요약으로 생성됐고, 기록 유지·기록 도전 run이 아직 없고,
 * 사용자가 닫지 않았을 때만 카드를 낸다. 피드백은 Room 값을 보기만 하고 생성·재조회 요청을 보내지 않는다.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PlacementSummaryViewModel
    @Inject
    constructor(
        private val feedback: FeedbackRepository,
        private val dismissals: PlacementCardDismissals,
    ) : ViewModel() {
        val card: StateFlow<PlacementSummaryCardState?> =
            feedback
                .observePlacementCandidate()
                .flatMapLatest { candidate ->
                    if (candidate == null || candidate.stageRunSaved) {
                        flowOf(null)
                    } else {
                        combine(feedback.observe(candidate.runId), dismissals.observe()) { view, dismissed ->
                            placementCard(candidate, view, dismissed)
                        }
                    }
                }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

        fun dismiss(runId: RunId) {
            viewModelScope.launch { dismissals.dismiss(runId) }
        }

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
        }
    }

/** 카드를 보일지 정한다(018 FR-047). 생성됨이 아니거나 배치 요약이 아니면 보이지 않는다. */
internal fun placementCard(
    candidate: PlacementCandidate?,
    view: FeedbackView,
    dismissed: Set<RunId>,
): PlacementSummaryCardState? {
    if (candidate == null || candidate.stageRunSaved || candidate.runId in dismissed) return null
    val ready = view as? FeedbackView.Ready ?: return null
    val sections = ready.sections?.takeIf { ready.placement } ?: return null
    return PlacementSummaryCardState(candidate.runId, sections)
}
