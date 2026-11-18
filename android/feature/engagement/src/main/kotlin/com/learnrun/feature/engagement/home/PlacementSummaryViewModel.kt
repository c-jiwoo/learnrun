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
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** 1단계 시트 배치 요약에 그릴 값. */
data class PlacementSummaryCardState(
    val runId: RunId,
    val sections: ReportSections,
)

/**
 * 018 US8 1단계 시트 배치 요약(FR-047). 가장 최근 유효한 첫 측정 run의 피드백이 배치 요약으로 생성됐고 기록 유지·기록 도전 run이 아직 없을 때만 낸다.
 *
 * 첫 측정 리포트는 시작 스테이지를 고른 뒤 서버가 만들어 앱의 마지막 동기화보다 늦게 끝난다. 그래서 요약을 보는 동안 결과가 아직 기다리는 중이면
 * 그 run 결과만 [REFRESH_EVERY]마다 [REFRESH_TRIES]번까지 다시 받는다(`refreshPending`, 생성 요청은 보내지 않는다). 저장소가 같은 run을 30초에 한 번만
 * 실제로 조회하므로 서버 호출은 3분에 여섯 번 안쪽이다. 결과가 기다림을 벗어나면 멈추고, 다시 기다리는 중이 되면 처음부터 다시 센다.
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

        private fun watch(candidate: PlacementCandidate) =
            channelFlow {
                var refresh: Job? = null
                feedback.observe(candidate.runId).collect { view ->
                    if (view is FeedbackView.Waiting) {
                        if (refresh?.isActive != true) {
                            refresh =
                                launch {
                                    repeat(REFRESH_TRIES) {
                                        feedback.refreshPending(candidate.runId)
                                        delay(REFRESH_EVERY)
                                    }
                                }
                        }
                    } else {
                        refresh?.cancel()
                        refresh = null
                    }
                    send(placementCard(candidate, view))
                }
            }

        internal companion object {
            const val STOP_TIMEOUT_MS = 5_000L

            // 서버는 사다리를 받은 뒤 보통 30초 안에 만든다(11/11 실기기). 서버 대기 한도(10분)보다 짧게 3분까지만 본다.
            val REFRESH_EVERY: Duration = 10.seconds
            const val REFRESH_TRIES = 18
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
