package com.learnrun.feature.tracking.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.designsystem.route.LiveRouteMapData
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.tracking.LiveRoute
import com.learnrun.core.domain.tracking.LiveRouteCurrent
import com.learnrun.core.domain.tracking.LiveRouteReader
import com.learnrun.core.domain.tracking.RecoveryDecision
import com.learnrun.core.domain.tracking.RecoveryPrompt
import com.learnrun.core.domain.tracking.RunSessionSnapshot
import com.learnrun.feature.tracking.audio.MetronomeController
import com.learnrun.feature.tracking.engine.ActiveRunSessionHolder
import com.learnrun.feature.tracking.engine.RunSessionControllerImpl
import com.learnrun.feature.tracking.service.RunNotification
import com.learnrun.feature.tracking.ui.map.LiveRouteMapFailures
import com.learnrun.feature.tracking.ui.map.LiveRouteMapper
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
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
    // 위치 서비스가 꺼져 기록을 멈췄으면 true(FR-008). 엔진 이벤트(LocationUnavailable) 연결 전이라 아직 화면 미리보기에서만 켠다.
    val locationLost: Boolean = false,
    // 지도에 그릴 실제 경로와 지금 위치(017). snapshot과 같은 run의 경로만 담는다.
    val route: LiveRouteMapData = LiveRouteMapData.EMPTY,
    val routeCurrent: LiveRouteCurrent? = null,
    // 이번 run에 카카오맵 오류가 나 대체 화면으로 바꿨으면 true(017 FR-011). run이 끝날 때까지 유지한다.
    val mapFailed: Boolean = false,
    val closingRecovery: RunSessionControllerImpl.ClosingRecovery? = null,
) {
    val finishSaveError: DomainError? get() = closingRecovery?.error ?: snapshot?.finishSaveError
}

enum class RunNotice {
    NOTIFICATION_OFF,
    CADENCE_UNAVAILABLE,
    VOICE_UNAVAILABLE,
    WATCH_START_FAILED,
    WATCH_DISCONNECTED,
}

/**
 * 달리기 화면 ViewModel(T046). snapshot을 구독하고 일시정지·재개·종료·복구 명령을 보낸다.
 * 종료를 확정하면 [finished]로 runId를 내 app 모듈이 009 결과 화면으로 보낸다.
 */
@HiltViewModel
class RunViewModel
    @Inject
    constructor(
        private val reader: ActiveRunSessionHolder,
        private val controller: RunSessionControllerImpl,
        private val notification: RunNotification,
        private val metronome: MetronomeController,
        private val routes: LiveRouteReader,
        private val mapFailures: LiveRouteMapFailures,
    ) : ViewModel() {
        private val dismissed = MutableStateFlow<Set<RunNotice>>(emptySet())
        private var finishJob: Job? = null

        /** 확정했지만 아직 결과 화면으로 보내지 않은 run. 구독 전에 끝났어도 다시 준다. 보낸 뒤 [onFinishedShown]을 부른다. */
        val finished: Flow<RunId> = reader.finishedRun.filterNotNull()

        /** 워밍업 3분을 못 채워 저장하지 않은 run. 결과 화면 대신 홈으로 보낸 뒤 [onDiscardedShown]을 부른다(009 FR-006). */
        val discarded: Flow<RunId> = reader.discardedRun.filterNotNull()

        // 같은 run의 경로만 지도 모델로 바꾼다. 긴 달리기에서도 메인 스레드를 막지 않게 Default에서 바꾼다.
        private val route: Flow<Pair<LiveRouteMapData, LiveRouteCurrent?>> =
            combine(reader.snapshot, routes.liveRoute, ::routeOfRun)
                .distinctUntilChanged()
                .map { LiveRouteMapper.map(it) to it?.current }
                .flowOn(Dispatchers.Default)

        val state: StateFlow<RunUiState> =
            combine(
                combine(
                    reader.snapshot,
                    controller.observeRecovery(),
                    dismissed,
                    metronome.suggestion,
                    controller.closingRecovery,
                ) { snapshot, recovery, closed, suggested, closing ->
                    RunUiState(snapshot, recovery, notices(snapshot) - closed, suggested, closingRecovery = closing)
                },
                route,
                mapFailures.failedRun,
            ) { base, (mapData, current), failedRun ->
                base.copy(route = mapData, routeCurrent = current, mapFailed = failedRun != null && failedRun == base.snapshot?.runId)
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), RunUiState())

        // 이 화면에서 본 측정 run. 종료되면 snapshot이 비워지므로 달리는 동안 기억해 두고, 끝났을 때 갈 결과 화면을 고른다(019 FR-013).
        // viewModelScope(메인)에서만 읽고 쓴다.
        private val assessmentRuns = mutableSetOf<RunId>()

        init {
            viewModelScope.launch { controller.checkRecovery() }
            viewModelScope.launch {
                reader.snapshot.filterNotNull().collect { if (it.kind == RunKind.ASSESSMENT) assessmentRuns += it.runId }
            }
        }

        /** 이 화면이 달리는 동안 본 측정 run이면 true다. 화면을 열기 전에 끝난 run은 모르므로 false다. */
        fun isAssessmentRun(runId: RunId): Boolean = runId in assessmentRuns

        fun onFinishedShown(runId: RunId) = reader.consumeFinished(runId)

        fun onDiscardedShown(runId: RunId) = reader.consumeDiscarded(runId)

        /** 카카오맵 오류. 이번 run이 끝날 때까지 지도 자리를 대체 화면으로 그린다. 기록·코칭은 그대로다. */
        fun onMapError() {
            reader.snapshot.value
                ?.runId
                ?.let(mapFailures::markFailed)
        }

        fun pause() = launch { controller.pause() }

        fun resume() = launch { controller.resume() }

        /** 일반 달리기는 길게 누르기(1.5초), 측정은 전용 종료 버튼에서 부른다. */
        fun finish() {
            if (finishJob?.isActive == true) return
            finishJob = viewModelScope.launch { controller.finish() }
        }

        fun recover(decision: RecoveryDecision) = launch { controller.recover(decision) }

        fun setMetronome(enabled: Boolean) = launch { controller.setMetronome(enabled) }

        fun setCoachingMuted(muted: Boolean) = launch { controller.setCoachingMuted(muted) }

        fun dismiss(notice: RunNotice) {
            dismissed.value = dismissed.value + notice
        }

        private fun notices(snapshot: RunSessionSnapshot?): Set<RunNotice> {
            if (snapshot == null) return emptySet()
            return buildSet {
                if (!notification.enabled) add(RunNotice.NOTIFICATION_OFF)
                if (snapshot.cadenceUnavailable) add(RunNotice.CADENCE_UNAVAILABLE)
                if (snapshot.voiceUnavailable) add(RunNotice.VOICE_UNAVAILABLE)
                if (snapshot.watchStartFailed) add(RunNotice.WATCH_START_FAILED)
                if (snapshot.watchDisconnected) add(RunNotice.WATCH_DISCONNECTED)
            }
        }

        private fun launch(block: suspend () -> Unit) {
            viewModelScope.launch { block() }
        }

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
        }
    }

/** 지금 화면의 run과 같은 run의 경로만 지도에 넘긴다(017 T035). 지난 run의 경로를 새 달리기 위에 그리지 않는다. */
internal fun routeOfRun(
    snapshot: RunSessionSnapshot?,
    route: LiveRoute?,
): LiveRoute? = route?.takeIf { snapshot != null && it.runId == snapshot.runId }
