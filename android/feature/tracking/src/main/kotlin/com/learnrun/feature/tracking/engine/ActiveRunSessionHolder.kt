package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.tracking.LiveRoute
import com.learnrun.core.domain.tracking.LiveRouteReader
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
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 진행 중 달리기 상태 창구(research 16절). 서비스의 RunEngine이 1초마다 갱신하고 화면·008·013이 구독한다.
 * 같은 프로세스 안의 Flow라 프로세스가 죽으면 사라진다. 구독자는 snapshot이 null이면 observeRecovery를 본다.
 * 달리기 화면 지도용 경로([liveRoute], 017)는 snapshot과 따로 엔진이 점을 저장할 때마다 갱신한다.
 */
@Singleton
class ActiveRunSessionHolder
    @Inject
    constructor() :
    RunSessionReader,
        LiveRouteReader {
        private val snapshotFlow = MutableStateFlow<RunSessionSnapshot?>(null)
        private val eventFlow = MutableSharedFlow<RunEvent>(extraBufferCapacity = EVENT_BUFFER)

        // 느린 구독자가 120개를 못 받으면 새 샘플을 더 넣지 못한다. 그때 그 샘플을 버리고 SamplesDropped로 알린다.
        private val sampleFlow = MutableSharedFlow<RunSample>(extraBufferCapacity = SAMPLE_BUFFER)
        private var dropped = 0

        override val snapshot: StateFlow<RunSessionSnapshot?> = snapshotFlow.asStateFlow()
        override val events: SharedFlow<RunEvent> = eventFlow.asSharedFlow()
        override val samples: SharedFlow<RunSample> = sampleFlow.asSharedFlow()

        private val routeFlow = MutableStateFlow<LiveRoute?>(null)

        override val liveRoute: StateFlow<LiveRoute?> = routeFlow.asStateFlow()

        fun publishRoute(route: LiveRoute) {
            routeFlow.value = route
        }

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

        // 결과 화면으로 보내지 않을 run. 015 시뮬레이터가 테스트 저장 공간에서 돌린 run은 끝나면 본 앱이 읽을 수 없는 DB에 남는다.
        private val silentRuns = ConcurrentHashMap.newKeySet<RunId>()

        /** [runId]가 끝나도 [finishedRun]에 내지 않는다. 결과 화면이 그 run을 찾지 못해 "기록을 찾을 수 없어요"를 보이지 않게 한다. */
        fun suppressFinished(runId: RunId) {
            silentRuns += runId
        }

        // 끝난 측정 run. 종료되면 snapshot이 비워지므로 종료를 알릴 때 kind를 같이 받아 둔다. 달리기 화면이 결과 화면을 고른다(019 FR-013).
        private val finishedAssessments = ConcurrentHashMap.newKeySet<RunId>()

        /** [kind]는 결과 화면을 고르는 데 쓴다. 모르면(워치 결과 등) null이고 일반 run처럼 009 결과로 보낸다. */
        fun markFinished(
            runId: RunId,
            kind: RunKind? = null,
        ) {
            if (silentRuns.remove(runId)) return
            if (kind == RunKind.ASSESSMENT) finishedAssessments += runId
            finishedFlow.value = runId
        }

        /** [markFinished]에서 측정으로 알린 run이면 true다. 크래시 뒤 복구로 닫은 run도 포함한다. */
        fun isFinishedAssessment(runId: RunId): Boolean = runId in finishedAssessments

        fun consumeFinished(runId: RunId) {
            finishedFlow.compareAndSet(runId, null)
            finishedAssessments -= runId
        }

        private val discardedFlow = MutableStateFlow<RunId?>(null)

        /**
         * 워밍업 3분을 못 채워 저장하지 않고 지운 run(009 FR-006, 2026-11-06). 결과 화면 대신 홈으로 보내고 안내한다.
         * [finishedRun]과 같은 이유로 값을 남겨 두고, 보낸 뒤 [consumeDiscarded]로 지운다.
         */
        val discardedRun: StateFlow<RunId?> = discardedFlow.asStateFlow()

        // 버티기 쉬는 시간 제한(30초)으로 끝나 지운 run. 홈 안내 문구를 고를 때 쓴다(006 FR-044).
        // 엔진 종료 코루틴이 넣고 UI가 읽고 지우므로 silentRuns처럼 동시 접근에 안전한 집합을 쓴다.
        private val restTimeoutDiscards = ConcurrentHashMap.newKeySet<RunId>()

        fun markDiscarded(
            runId: RunId,
            restTimeout: Boolean = false,
        ) {
            if (silentRuns.remove(runId)) return
            if (restTimeout) restTimeoutDiscards += runId
            discardedFlow.value = runId
        }

        /** [markDiscarded]에서 쉬는 시간 제한으로 끝났다고 알린 run이면 true다. */
        fun isRestTimeoutDiscard(runId: RunId): Boolean = runId in restTimeoutDiscards

        fun consumeDiscarded(runId: RunId) {
            discardedFlow.compareAndSet(runId, null)
            restTimeoutDiscards -= runId
        }

        /** 달리기가 끝나면 snapshot과 경로를 비운다. 아직 알리지 못한 버린 샘플 수가 있으면 먼저 알린다. */
        fun clear() {
            if (dropped > 0) eventFlow.tryEmit(RunEvent.SamplesDropped(dropped))
            snapshotFlow.value = null
            routeFlow.value = null
            dropped = 0
        }

        companion object {
            const val SAMPLE_BUFFER = 120
            private const val EVENT_BUFFER = 64
        }
    }
