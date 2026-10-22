package com.learnrun.feature.report

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.report.DiscardOutcome
import com.learnrun.core.domain.report.ReportDetail
import com.learnrun.core.domain.report.ReportDetailRepository
import com.learnrun.core.domain.report.ReportRuleSet
import com.learnrun.core.domain.report.UploadHoldRepository
import com.learnrun.core.domain.report.slot.AiFeedbackSlot
import com.learnrun.core.domain.report.slot.AiFeedbackSource
import com.learnrun.core.domain.report.slot.FatigueSectionSource
import com.learnrun.core.domain.report.slot.XpBadge
import com.learnrun.core.domain.report.slot.XpSource
import com.learnrun.feature.report.di.ReportBackgroundScope
import com.learnrun.feature.report.navigation.ReportEntry
import com.learnrun.feature.report.navigation.ReportRoutes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** 화면이 한 번만 처리하는 일. */
sealed interface ResultEvent {
    /** "버리기"로 기록을 지웠다. 화면을 닫는다. */
    data object Close : ResultEvent
}

/**
 * 결과 화면 ViewModel(T044). Room의 run·기기 보조값·hold 행과 다른 스펙 자리를 관찰해 [ResultUiState]를 만든다.
 * hold 여부는 캐시하지 않고 매번 Room 값을 쓴다. 그래서 hold가 풀린 뒤 복원된 화면에는 "저장할까요?"가 없다.
 * 짧은 기록 질문에 답하지 않고 화면을 떠나면([onCleared]) hold를 푼다(FR-006). 화면 닫기 동작은 화면이 받은 콜백이 한다.
 */
@HiltViewModel
class ResultViewModel
    @Inject
    constructor(
        private val savedStateHandle: SavedStateHandle,
        runs: RunRepository,
        details: ReportDetailRepository,
        private val holds: UploadHoldRepository,
        private val fatigueSource: FatigueSectionSource,
        aiFeedbackSource: AiFeedbackSource,
        xpSource: XpSource,
        private val rules: ReportRuleSet,
        @param:ReportBackgroundScope private val backgroundScope: CoroutineScope,
        // 연결 지점(T041·T046 합친 뒤):
        // - finalize: FinalizeRunResultUseCase. entry == FINISH일 때 init에서 한 번 부르고 FinalizeOutcome.Failed면 재시도 안내를 둔다.
        //   재열람(RECORDS·NOTIFICATION)에서는 부르지 않는다.
        // - celebration: MilestoneCelebration.find(runId, entry)로 보일 대상을 찾아 상태에 넣고, 화면이 보인 뒤 markShown을 부른다.
        //   화면은 그 대상을 ResultScreenSlots.celebration(CelebrationBanner)으로 그린다.
    ) : ViewModel() {
        private val runId: RunId? =
            savedStateHandle.get<String>(ReportRoutes.RUN_ID)?.let { Id.parse(it, ReportRoutes.RUN_ID).getOrNull() }
        private val entry: ReportEntry = ReportEntry.from(savedStateHandle.get<String>(ReportRoutes.ENTRY))

        // 짧은 기록 질문의 답. 프로세스가 다시 만들어져도 다시 묻지 않게 SavedStateHandle에 둔다.
        private val answer = savedStateHandle.getStateFlow<String?>(KEY_ANSWER, null)

        // 마지막으로 그린 상태가 hold 질문에 답하지 않은 상태였는지. 화면을 떠날 때 hold를 풀지 정한다.
        @Volatile
        private var unansweredHold = false

        private val eventChannel = Channel<ResultEvent>(Channel.BUFFERED)
        val events: Flow<ResultEvent> = eventChannel.receiveAsFlow()

        val uiState: StateFlow<ResultUiState> =
            if (runId == null) {
                MutableStateFlow(ResultUiState.Missing)
            } else {
                combine(
                    runs.observe(runId),
                    details.observe(runId),
                    holds.observeHeld(runId),
                    aiFeedbackSource.observe(runId),
                    xpSource.observe(runId),
                    answer,
                ) { values ->
                    val record = values[0] as RunRecord?
                    val held = values[2] as Boolean
                    val state =
                        ResultUiStateFactory.create(
                            record = record,
                            detail = values[1] as ReportDetail?,
                            held = held,
                            entry = entry,
                            answer = (values[5] as String?)?.let(ShortRunAnswer::valueOf),
                            fatigue = record?.let(fatigueSource::section),
                            aiFeedback = values[3] as AiFeedbackSlot,
                            xp = values[4] as XpBadge?,
                            rules = rules,
                        )
                    held to state
                }.onEach { (held, state) ->
                    unansweredHold = held && (state as? ResultUiState.Ready)?.header?.shortRun == ShortRunNotice.ASK
                }.map { (_, state) -> state }
                    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), ResultUiState.Loading)
            }

        /** "보관": hold를 풀어 판정 없이 보관하고 보낸다. "워치만" 기록은 hold가 없어 답만 남긴다. */
        fun keep() {
            val id = runId ?: return
            unansweredHold = false
            viewModelScope.launch {
                holds.release(id)
                savedStateHandle[KEY_ANSWER] = ShortRunAnswer.KEPT.name
            }
        }

        /**
         * "버리기": hold가 있으면 로컬에서 지운다. 이미 서버에 반영된 기록(저장소가 KEPT)과 hold가 없는 "워치만" 기록은
         * 지우지 않고 "판정 없이 보관" 문구를 보인다.
         */
        fun discard() {
            val id = runId ?: return
            unansweredHold = false
            viewModelScope.launch {
                val held = holds.isHeld(id).getOrNull() == true
                val outcome = if (held) holds.discard(id) else DomainResult.Success(DiscardOutcome.KEPT)
                when (outcome.getOrNull()) {
                    DiscardOutcome.DISCARDED -> eventChannel.send(ResultEvent.Close)

                    DiscardOutcome.KEPT -> savedStateHandle[KEY_ANSWER] = ShortRunAnswer.DISCARD_KEPT.name

                    // 지우지 못했으면 질문을 남긴다. 화면을 떠나면 hold를 푼다.
                    null -> unansweredHold = held
                }
            }
        }

        override fun onCleared() {
            val id = runId
            // 답하지 않고 화면을 떠났다. viewModelScope는 이미 취소돼 앱 범위에서 푼다.
            if (id != null && unansweredHold) {
                unansweredHold = false
                backgroundScope.launch { holds.release(id) }
            }
            super.onCleared()
        }

        private companion object {
            const val KEY_ANSWER = "report_short_run_answer"
            const val STOP_TIMEOUT_MS = 5_000L
        }
    }
