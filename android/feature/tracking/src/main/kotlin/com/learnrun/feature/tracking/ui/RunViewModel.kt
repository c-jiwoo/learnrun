package com.learnrun.feature.tracking.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.tracking.RecoveryDecision
import com.learnrun.core.domain.tracking.RecoveryPrompt
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.domain.tracking.RunSessionReader
import com.learnrun.core.domain.tracking.RunSessionSnapshot
import com.learnrun.feature.tracking.audio.MetronomeController
import com.learnrun.feature.tracking.engine.RunSessionControllerImpl
import com.learnrun.feature.tracking.service.RunNotification
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** 달리기 화면 상태. 안내 카드는 달리기마다 한 번만 보이고 닫으면 다시 뜨지 않는다. */
data class RunUiState(
    val snapshot: RunSessionSnapshot? = null,
    val recovery: RecoveryPrompt? = null,
    val notices: Set<RunNotice> = emptySet(),
    // 008 요청을 켜지 않고 제안만 했으면 true(FR-028).
    val metronomeSuggested: Boolean = false,
)

enum class RunNotice {
    NOTIFICATION_OFF,
    CADENCE_UNAVAILABLE,
    VOICE_UNAVAILABLE,
}

/**
 * 달리기 화면 ViewModel(T046). snapshot을 구독하고 일시정지·재개·종료·복구 명령을 보낸다.
 * 종료 확정(Finished)이 오면 [finished]로 runId를 내 app 모듈이 009 결과 화면으로 보낸다.
 */
@HiltViewModel
class RunViewModel
    @Inject
    constructor(
        reader: RunSessionReader,
        private val controller: RunSessionControllerImpl,
        private val notification: RunNotification,
        private val metronome: MetronomeController,
    ) : ViewModel() {
        private val dismissed = MutableStateFlow<Set<RunNotice>>(emptySet())
        private val finishedRuns = Channel<RunId>(Channel.BUFFERED)

        val finished: Flow<RunId> = finishedRuns.receiveAsFlow()

        val state: StateFlow<RunUiState> =
            combine(
                reader.snapshot,
                controller.observeRecovery(),
                dismissed,
                metronome.suggestion,
            ) { snapshot, recovery, closed, suggested ->
                RunUiState(snapshot, recovery, notices(snapshot) - closed, suggested)
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), RunUiState())

        init {
            viewModelScope.launch { controller.checkRecovery() }
            viewModelScope.launch {
                reader.events.collect { event -> if (event is RunEvent.Finished) finishedRuns.send(event.runId) }
            }
        }

        fun pause() = launch { controller.pause() }

        fun resume() = launch { controller.resume() }

        /** 길게 누르기(1.5초)를 마쳤을 때만 부른다. */
        fun finish() = launch { controller.finish() }

        fun recover(decision: RecoveryDecision) = launch { controller.recover(decision) }

        fun setMetronome(enabled: Boolean) = launch { controller.setMetronome(enabled) }

        fun dismiss(notice: RunNotice) {
            dismissed.value = dismissed.value + notice
        }

        private fun notices(snapshot: RunSessionSnapshot?): Set<RunNotice> {
            if (snapshot == null) return emptySet()
            return buildSet {
                if (!notification.enabled) add(RunNotice.NOTIFICATION_OFF)
                if (snapshot.cadenceUnavailable) add(RunNotice.CADENCE_UNAVAILABLE)
                if (snapshot.voiceUnavailable) add(RunNotice.VOICE_UNAVAILABLE)
            }
        }

        private fun launch(block: suspend () -> Unit) {
            viewModelScope.launch { block() }
        }

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
        }
    }
