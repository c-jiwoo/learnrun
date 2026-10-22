package com.learnrun.feature.fatigue

import com.learnrun.core.domain.fatigue.FatigueSignalSource
import com.learnrun.core.domain.fatigue.SignalSnapshot
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.FatigueSignal
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 달리는 중 신호 공개(contracts/live-coaching.md "008 → 006·007·009: 신호"). 프로세스 안 값이고 저장 원본은 001 `fatigueSignals`다.
 * [events]는 신호가 열릴 때와 닫힐 때 한 번씩 낸다(replay 0, buffer 16). 구독자가 없으면 버린다.
 */
@Singleton
class FatigueSignalFeed
    @Inject
    constructor() : FatigueSignalSource {
        private val eventFlow = MutableSharedFlow<FatigueSignal>(replay = 0, extraBufferCapacity = EVENT_BUFFER)
        private val snapshots = ConcurrentHashMap<RunId, MutableStateFlow<SignalSnapshot>>()

        override val events: SharedFlow<FatigueSignal> = eventFlow.asSharedFlow()

        override fun observe(runId: RunId): StateFlow<SignalSnapshot> = stateOf(runId).asStateFlow()

        /** 세션을 새로 시작하거나 복원할 때 지금 신호로 맞춘다. 이벤트는 내지 않는다. */
        fun reset(
            runId: RunId,
            signals: List<FatigueSignal>,
        ) {
            stateOf(runId).value = SignalSnapshot(runId, signals)
        }

        /** 신호가 열리거나 닫혔다. 상태를 바꾸고 이벤트를 한 번 낸다. */
        suspend fun publish(
            runId: RunId,
            signal: FatigueSignal,
        ) {
            update(runId, signal)
            eventFlow.emit(signal)
        }

        /** 기존 관찰자에게 종료를 알리고 보관한 신호와 runId 참조를 해제한다. SharedFlow 자체는 다른 달리기도 쓰므로 닫지 않는다. */
        fun finish(runId: RunId) {
            snapshots.remove(runId)?.value = SignalSnapshot(runId, emptyList(), closed = true)
        }

        internal val retainedRunCount: Int get() = snapshots.size

        /** 발화 여부처럼 이벤트 없이 상태만 바꾼다. */
        fun update(
            runId: RunId,
            signal: FatigueSignal,
        ) {
            stateOf(runId).update { snapshot ->
                val others = snapshot.signals.filterNot { it.id == signal.id }
                snapshot.copy(signals = (others + signal).sortedBy { it.startedAt })
            }
        }

        private fun stateOf(runId: RunId): MutableStateFlow<SignalSnapshot> =
            snapshots.getOrPut(runId) { MutableStateFlow(SignalSnapshot(runId, emptyList())) }

        private companion object {
            const val EVENT_BUFFER = 16
        }
    }
