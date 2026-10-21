package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.domain.tracking.RunSample
import com.learnrun.core.domain.tracking.RunSessionReader
import com.learnrun.core.domain.tracking.RunSessionSnapshot
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 진행 중 달리기 상태 창구(research 16절). 서비스의 RunEngine이 1초마다 갱신하고 화면·007·008·013이 구독한다.
 * 같은 프로세스 안의 Flow라 프로세스가 죽으면 사라진다. 구독자는 snapshot이 null이면 observeRecovery를 본다.
 */
@Singleton
class ActiveRunSessionHolder
    @Inject
    constructor() : RunSessionReader {
        private val snapshotFlow = MutableStateFlow<RunSessionSnapshot?>(null)
        private val eventFlow = MutableSharedFlow<RunEvent>(extraBufferCapacity = EVENT_BUFFER)

        // 느린 구독자가 120개를 못 받으면 새 샘플을 더 넣지 못한다. 그때 그 샘플을 버리고 SamplesDropped로 알린다.
        private val sampleFlow = MutableSharedFlow<RunSample>(extraBufferCapacity = SAMPLE_BUFFER)
        private var dropped = 0

        override val snapshot: StateFlow<RunSessionSnapshot?> = snapshotFlow.asStateFlow()
        override val events: SharedFlow<RunEvent> = eventFlow.asSharedFlow()
        override val samples: SharedFlow<RunSample> = sampleFlow.asSharedFlow()

        fun publish(snapshot: RunSessionSnapshot?) {
            snapshotFlow.value = snapshot
        }

        fun emit(event: RunEvent) {
            eventFlow.tryEmit(event)
        }

        fun emit(sample: RunSample) {
            if (sampleFlow.tryEmit(sample)) {
                if (dropped > 0) {
                    eventFlow.tryEmit(RunEvent.SamplesDropped(dropped))
                    dropped = 0
                }
            } else {
                dropped += 1
            }
        }

        private val finishedFlow = MutableStateFlow<RunId?>(null)

        /**
         * 확정했지만 아직 결과 화면으로 보내지 않은 run. events의 Finished는 replay가 없어 화면 밖에서 끝나면 놓친다.
         * 이 값은 남아 있어 달리기 화면이 나중에 열려도 결과로 보낼 수 있다(FR-004). 보낸 뒤 [consumeFinished]로 지운다.
         */
        val finishedRun: StateFlow<RunId?> = finishedFlow.asStateFlow()

        fun markFinished(runId: RunId) {
            finishedFlow.value = runId
        }

        fun consumeFinished(runId: RunId) {
            finishedFlow.compareAndSet(runId, null)
        }

        /** 달리기가 끝나면 snapshot을 비운다. 아직 알리지 못한 버린 샘플 수가 있으면 먼저 알린다. */
        fun clear() {
            if (dropped > 0) eventFlow.tryEmit(RunEvent.SamplesDropped(dropped))
            snapshotFlow.value = null
            dropped = 0
        }

        companion object {
            const val SAMPLE_BUFFER = 120
            private const val EVENT_BUFFER = 64
        }
    }
