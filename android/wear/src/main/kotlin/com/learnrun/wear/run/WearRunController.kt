package com.learnrun.wear.run

import com.learnrun.core.data.watch.StoredWatchRun
import com.learnrun.core.data.watch.StoredWatchRunState
import com.learnrun.core.data.watch.WatchPrepReceiver
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import com.learnrun.wear.sensor.WearGpsState
import com.learnrun.wear.sensor.WearSensorSample
import com.learnrun.wear.storage.StoredWatchRunStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.util.logging.Logger

/** 워치 화면 상태(013 US6). */
sealed interface WearRunUiState {
    /** 오늘의 유효한 준비값이 없다. 휴대폰 시작 화면에서 다시 준비하라고 안내한다(US6-11). */
    data object NoPrep : WearRunUiState

    data class Ready(
        val prep: WatchPrepEnvelope,
        val gps: WearGpsState,
    ) : WearRunUiState

    data class Recovery(
        val prompt: WearRecoveryPrompt,
    ) : WearRunUiState

    data class Running(
        val snapshot: WearRunSnapshot,
        val durationAxis: Boolean,
    ) : WearRunUiState

    /** 끝냈지만 아직 phone에 넘기지 못했다(US6-8). */
    data class Summary(
        val tracking: Tracking,
        val rejected: Boolean,
    ) : WearRunUiState
}

/** 워치가 쓰는 센서·시계·서비스 경계. 테스트는 대역을 쓴다. */
interface WearRunDevice {
    val gpsState: StateFlow<WearGpsState>

    fun locations(): Flow<LocationFix>

    fun samples(): Flow<WearSensorSample>

    suspend fun prepare()

    suspend fun start()

    suspend fun pause()

    suspend fun resume()

    suspend fun end()

    fun elapsedRealtimeNanos(): Long

    fun vibrate(haptic: WearHaptic)

    fun keepAlive(on: Boolean)
}

/**
 * WATCH 단독 달리기 orchestration(013 US6, T038~T042).
 *
 * - [refresh]: 보관 중인 기록(복구·전송 대기)을 먼저 보고, 없으면 오늘의 준비값을 [WatchPrepReceiver.loadForStart]로 읽는다.
 *   준비값이 없거나 오늘 것이 아니면 시작을 막는다. 013은 ID·snapshot을 만들지 않는다.
 * - [start]: GPS가 잡혔을 때만 시작한다. 센서를 켜고 1초 tick·10초 중간 저장을 돌린다.
 * - [finish]: tracking을 확정해 보관 상태를 COMPLETED로 바꾸고 전송을 건다.
 * - [recover]: 이어 가면 중간 저장 지점부터, 아니면 그 지점에서 끝낸 것으로 둔다.
 */
class WearRunController(
    private val prepReceiver: WatchPrepReceiver,
    private val store: StoredWatchRunStore,
    private val device: WearRunDevice,
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val onFinished: suspend () -> Unit = {},
    private val config: TrackingRuleConfig = TrackingRuleConfig.DEFAULT,
) {
    private val mutex = Mutex()
    private val recovery = WearRunRecovery(store)
    private val stateFlow = MutableStateFlow<WearRunUiState>(WearRunUiState.NoPrep)
    val state: StateFlow<WearRunUiState> = stateFlow.asStateFlow()

    private var engine: WearRunEngine? = null
    private var prep: WatchPrepEnvelope? = null
    private var loop: Job? = null
    private var lastCheckpointNanos = 0L

    /** 화면이 열릴 때마다 부른다. */
    suspend fun refresh() =
        mutex.withLock {
            if (engine != null) return@withLock
            recovery.pending()?.let { pending ->
                val prompt = recovery.prompt(pending)
                if (prompt != null) {
                    stateFlow.value = WearRunUiState.Recovery(prompt)
                    return@withLock
                }
                store.delete(pending.runId)
            }
            store.list().lastOrNull { it.tracking.endedAt != null }?.let { done ->
                stateFlow.value = WearRunUiState.Summary(done.tracking, done.rejected)
                return@withLock
            }
            when (val loaded = prepReceiver.loadForStart()) {
                is DomainResult.Success -> {
                    prep = loaded.value
                    stateFlow.value = WearRunUiState.Ready(loaded.value, device.gpsState.value)
                    scope.launch { prepareGps() }
                }

                is DomainResult.Failure -> {
                    prep = null
                    stateFlow.value = WearRunUiState.NoPrep
                }
            }
        }

    private suspend fun prepareGps() {
        try {
            device.prepare()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warning("워치 GPS 준비 실패: ${e.javaClass.simpleName}")
        }
        device.gpsState.collect { gps ->
            mutex.withLock {
                val current = stateFlow.value
                if (current is WearRunUiState.Ready) stateFlow.value = current.copy(gps = gps)
            }
        }
    }

    /** GPS가 잡힌 준비 상태에서만 시작한다. */
    suspend fun start(): DomainResult<RunId> =
        mutex.withLock {
            val current = stateFlow.value as? WearRunUiState.Ready ?: return@withLock DomainResult.Failure(DomainError.Unavailable())
            if (current.gps != WearGpsState.READY) return@withLock DomainResult.Failure(DomainError.Unavailable())
            val envelope = current.prep
            val startedAt = clock.now()
            // 준비값의 날짜를 시작 시각으로 다시 확인한다. 자정을 넘겼으면 막는다.
            val valid = envelope.validateForStart(startedAt)
            if (valid is DomainResult.Failure) {
                stateFlow.value = WearRunUiState.NoPrep
                return@withLock valid
            }
            val startNanos = device.elapsedRealtimeNanos()
            val fresh = WearRunEngine(envelope, startedAt, startNanos, config)
            if (!store.save(
                    StoredWatchRun(envelope, startedAt, StoredWatchRunState.RECORDING, fresh.current(), fresh.checkpoint(startNanos)),
                )
            ) {
                return@withLock DomainResult.Failure(DomainError.Unavailable())
            }
            try {
                device.start()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                store.delete(envelope.snapshot.runId)
                logger.warning("워치 측정 시작 실패: ${e.javaClass.simpleName}")
                return@withLock DomainResult.Failure(DomainError.Unavailable())
            }
            run(fresh)
            DomainResult.Success(envelope.snapshot.runId)
        }

    suspend fun pause() =
        mutex.withLock {
            val active = engine ?: return@withLock
            active.pause(device.elapsedRealtimeNanos())
            quietly { device.pause() }
            publish(active)
            persist(active, StoredWatchRunState.PAUSED)
        }

    suspend fun resume() =
        mutex.withLock {
            val active = engine ?: return@withLock
            active.resume(device.elapsedRealtimeNanos())
            quietly { device.resume() }
            publish(active)
            persist(active, StoredWatchRunState.RECORDING)
        }

    suspend fun finish(reason: FinishReason = FinishReason.USER) =
        mutex.withLock {
            val active = engine ?: return@withLock
            complete(active, active.finish(device.elapsedRealtimeNanos(), reason))
        }

    /** 강제 종료 뒤 복구 답. */
    suspend fun recover(continueRun: Boolean) =
        mutex.withLock {
            val pending = recovery.pending() ?: return@withLock
            val checkpoint = pending.checkpoint ?: return@withLock
            val resumeNanos = device.elapsedRealtimeNanos()
            val restored =
                WearRunEngine(
                    pending.prep,
                    pending.startedAt,
                    resumeNanos,
                    config,
                    WearRunEngine.Restored(pending.tracking, checkpoint, resumeNanos),
                )
            if (!continueRun) {
                // 중간 저장 지점에서 끝낸 것으로 둔다. 공백은 넣지 않는다.
                val tracking = restored.finish(resumeNanos, FinishReason.APP_EXIT).copy(endedAt = checkpoint.at)
                complete(restored, tracking, pending)
                return@withLock
            }
            restored.markResumedAt(clock.now())
            try {
                device.start()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warning("워치 측정 재시작 실패: ${e.javaClass.simpleName}")
                return@withLock
            }
            run(restored)
        }

    private fun run(active: WearRunEngine) {
        engine = active
        prep = null
        lastCheckpointNanos = device.elapsedRealtimeNanos()
        publish(active)
        device.keepAlive(true)
        loop =
            scope.launch {
                launch { device.locations().collect { fix -> mutex.withLock { engine?.onLocation(fix) } } }
                launch { device.samples().collect { sample -> mutex.withLock { engine?.onSample(sample) } } }
                while (isActive) {
                    delay(TICK_MS)
                    mutex.withLock {
                        val current = engine ?: return@withLock
                        val nowNanos = device.elapsedRealtimeNanos()
                        val result = current.tick(nowNanos)
                        result.haptic?.let { device.vibrate(it) }
                        publish(current)
                        if (nowNanos - lastCheckpointNanos >= config.checkpointIntervalMs * NANOS_PER_MS) {
                            lastCheckpointNanos = nowNanos
                            persist(
                                current,
                                if (current.state ==
                                    RunSessionState.PAUSED
                                ) {
                                    StoredWatchRunState.PAUSED
                                } else {
                                    StoredWatchRunState.RECORDING
                                },
                            )
                        }
                    }
                }
            }
    }

    private suspend fun complete(
        active: WearRunEngine,
        tracking: Tracking,
        stored: StoredWatchRun? = null,
    ) {
        loop?.cancel()
        loop = null
        engine = null
        quietly { device.end() }
        device.keepAlive(false)
        val base = stored ?: store.get(tracking.runIdOf(active)) ?: return
        val completed = base.copy(state = StoredWatchRunState.COMPLETED, tracking = tracking, checkpoint = null)
        if (!store.save(completed)) logger.warning("워치 기록 완료 저장 실패")
        stateFlow.value = WearRunUiState.Summary(tracking, rejected = false)
        scope.launch { onFinished() }
    }

    private fun Tracking.runIdOf(active: WearRunEngine): RunId = store.list().first { it.startedAt == active.startedAt }.runId

    private fun persist(
        active: WearRunEngine,
        state: StoredWatchRunState,
    ) {
        val nowNanos = device.elapsedRealtimeNanos()
        val stored = store.list().firstOrNull { it.startedAt == active.startedAt } ?: return
        store.save(stored.copy(state = state, tracking = active.current(), checkpoint = active.checkpoint(nowNanos)))
    }

    private fun publish(active: WearRunEngine) {
        stateFlow.value = WearRunUiState.Running(active.snapshot, active.durationAxis)
    }

    /** phone이 저장해 원본이 지워졌으면 요약을 닫는다. */
    suspend fun onTransferred() =
        mutex.withLock {
            if (stateFlow.value is WearRunUiState.Summary && engine == null) {
                if (store.list().none { it.tracking.endedAt != null }) stateFlow.value = WearRunUiState.NoPrep
            }
        }

    private suspend fun quietly(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warning("워치 센서 조작 실패: ${e.javaClass.simpleName}")
        }
    }

    companion object {
        private const val TICK_MS = 1_000L
        private const val NANOS_PER_MS = 1_000_000L
        private val logger = Logger.getLogger(WearRunController::class.java.name)

        /** 준비값이 오래됐는지 볼 때 쓰는 여유(초안 값). 날짜 검사는 snapshot 날짜 기준이다. */
        val PREP_STALE: Duration = Duration.ofDays(1)
    }
}
