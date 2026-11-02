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
import com.learnrun.core.domain.watch.HeartRatePolicy
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import com.learnrun.wear.connection.WearStartFailure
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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.logging.Logger

/** 워치 화면 상태(013 US6). */
sealed interface WearRunUiState {
    /** PHONE_WATCH 시작 요청은 받았지만 완료하지 못했다. 준비 미수신과 구분한다. */
    data class StartFailed(
        val reason: WearStartFailure,
    ) : WearRunUiState

    data class PhoneWatch(
        val heartRateBpm: Int?,
        val paused: Boolean,
        val startAckFailed: Boolean = false,
        val maxHeartRateBpm: Int? = null,
        val heartRateTrusted: Boolean = true,
    ) : WearRunUiState {
        val heartRateProgress: Float?
            get() = HeartRatePolicy.gaugeProgress(heartRateBpm, maxHeartRateBpm, heartRateTrusted)
    }

    /** 오늘의 유효한 준비값이 없거나 이미 사용했다. 휴대폰에서 다시 준비하도록 안내한다(US6-11). */
    data class NoPrep(
        val pendingTransfers: Int = 0,
    ) : WearRunUiState

    /** 준비값은 있지만 워치 위치 권한이 없어 GPS를 찾을 수 없다. 권한을 요청할 수 있게 한다(US6-1). */
    data class NeedsLocation(
        val pendingTransfers: Int = 0,
    ) : WearRunUiState

    data class Ready(
        val prep: WatchPrepEnvelope,
        val gps: WearGpsState,
        // 아직 phone에 넘기지 못한 끝난 기록 수. 새 달리기를 막지 않는다.
        val pendingTransfers: Int = 0,
    ) : WearRunUiState

    data class Recovery(
        val prompt: WearRecoveryPrompt,
    ) : WearRunUiState

    data class Running(
        val snapshot: WearRunSnapshot,
        val durationAxis: Boolean,
    ) : WearRunUiState

    /** 끝냈지만 아직 phone에 넘기지 못했고 새 달리기에 쓸 준비값도 없다(US6-8). */
    data class Summary(
        val tracking: Tracking,
        val rejected: Boolean,
    ) : WearRunUiState
}

/** 워치가 쓰는 센서·시계·서비스 경계. 테스트는 대역을 쓴다. */
interface WearRunDevice {
    val gpsState: StateFlow<WearGpsState>

    fun locations(): Flow<LocationFix>

    /** Doppler 속도(단조 시각 ns, m/s). 위치와 다른 시각으로 온다. */
    fun speeds(): Flow<Pair<Long, Double>>

    fun samples(): Flow<WearSensorSample>

    /** WATCH 단독 측정은 위치를 기록하므로 정확한 위치 권한이 있어야 GPS를 준비할 수 있다. */
    fun hasLocationPermission(): Boolean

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
 * - [refresh]: 복구 질문 → 오늘의 준비값이 있으면 시작 화면(전송 대기 수 표시) → 준비값이 없을 때만 마지막 기록 요약 순으로 보여 준다.
 *   전송 대기 기록은 새 번호로 준비한 달리기를 막지 않는다. 준비값이 없거나 오늘 것이 아니거나 이미 썼으면 시작을 막는다.
 *   013은 ID·snapshot을 만들지 않는다. 준비값이 있어도 위치 권한이 없으면 GPS 준비를 띄우지 않고 권한 안내를 보여 준다.
 * - [start]: GPS가 잡혔을 때만 시작한다. 센서를 켜고 1초 tick·10초 중간 저장을 돌린다. GPS 준비 Job은 하나만 둔다.
 * - [finish]: tracking을 확정해 보관 상태를 COMPLETED로 바꾸고 전송을 건다. 보관 파일은 시작 때의 runId로 찾는다.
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
    private val stateFlow = MutableStateFlow<WearRunUiState>(WearRunUiState.NoPrep())
    val state: StateFlow<WearRunUiState> = stateFlow.asStateFlow()

    @Volatile
    private var engine: WearRunEngine? = null

    /** WATCH 단독 기록 중이면 true다. 계정 삭제를 미룰 때 본다. */
    val isRunning: Boolean get() = engine != null
    private var active: StoredWatchRun? = null
    private var loop: Job? = null
    private var prepareJob: Job? = null
    private var phoneWatchActive = false
    private var lastCheckpointNanos = 0L

    /** 화면이 열릴 때마다 부른다. */
    suspend fun refresh() = mutex.withLock { recompute() }

    private suspend fun recompute() {
        if (engine != null || phoneWatchActive) return
        recovery.pending()?.let { pending ->
            val prompt = recovery.prompt(pending)
            if (prompt != null) {
                stateFlow.value = WearRunUiState.Recovery(prompt)
                return
            }
            store.delete(pending.runId)
        }
        val finished = store.list().filter { it.tracking.endedAt != null }
        // 거절된 기록은 다시 보내지 않으므로 보낼 기록 수에 넣지 않는다.
        val pendingTransfers = finished.count { !it.rejected }
        val loaded = prepReceiver.loadForStart()
        if (loaded is DomainResult.Success && !store.wasStarted(loaded.value.snapshot.runId)) {
            if (!device.hasLocationPermission()) {
                stopPreparing()
                stateFlow.value = WearRunUiState.NeedsLocation(pendingTransfers)
                return
            }
            stateFlow.value = WearRunUiState.Ready(loaded.value, device.gpsState.value, pendingTransfers)
            ensurePreparing()
        } else {
            stopPreparing()
            val last = finished.lastOrNull()
            stateFlow.value =
                if (last != null) WearRunUiState.Summary(last.tracking, last.rejected) else WearRunUiState.NoPrep(pendingTransfers)
        }
    }

    // GPS 준비는 한 번만 띄운다. 화면을 여닫아도 쌓이지 않고, 시작·종료 때 끝낸다.
    private fun ensurePreparing() {
        if (prepareJob?.isActive == true) return
        prepareJob =
            scope.launch {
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
    }

    private fun stopPreparing() {
        prepareJob?.cancel()
        prepareJob = null
    }

    /** PHONE_WATCH 화면 뒤에 이전 WATCH 준비가 남지 않게 영구 준비값과 화면 상태를 함께 비운다. */
    suspend fun enterPhoneWatch(): DomainResult<Unit> =
        mutex.withLock {
            if (engine != null) return@withLock DomainResult.Failure(DomainError.Conflict("WATCH_RUN_ACTIVE"))
            val cleared = prepReceiver.invalidate()
            if (cleared is DomainResult.Failure) return@withLock cleared
            val pending = pendingTransfers()
            stopPreparing()
            phoneWatchActive = true
            stateFlow.value = WearRunUiState.NoPrep(pending)
            DomainResult.Success(Unit)
        }

    /** PHONE_WATCH 종료·시작 실패 뒤에는 재전송 대기 기록을 보존한 채 휴대폰 조작 안내로 돌아간다. */
    suspend fun leavePhoneWatch() =
        mutex.withLock {
            if (!phoneWatchActive || engine != null) return@withLock
            phoneWatchActive = false
            stateFlow.value = WearRunUiState.NoPrep(pendingTransfers())
        }

    private fun pendingTransfers(): Int = store.list().count { it.tracking.endedAt != null && !it.rejected }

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
                recompute()
                return@withLock valid
            }
            val startNanos = device.elapsedRealtimeNanos()
            val fresh = WearRunEngine(envelope, startedAt, startNanos, config)
            val stored = StoredWatchRun(envelope, startedAt, StoredWatchRunState.RECORDING, fresh.current(), fresh.checkpoint(startNanos))
            if (!store.create(stored)) {
                recompute()
                return@withLock DomainResult.Failure(DomainError.Unavailable())
            }
            try {
                device.start()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!store.discardFailedStart(stored)) recompute()
                logger.warning("워치 측정 시작 실패: ${e.javaClass.simpleName}")
                return@withLock DomainResult.Failure(DomainError.Unavailable())
            }
            run(fresh, stored)
            DomainResult.Success(stored.runId)
        }

    suspend fun pause() =
        mutex.withLock {
            val running = engine ?: return@withLock
            running.pause(device.elapsedRealtimeNanos())
            quietly { device.pause() }
            publish(running)
            persist(running, StoredWatchRunState.PAUSED)
        }

    suspend fun resume() =
        mutex.withLock {
            val running = engine ?: return@withLock
            running.resume(device.elapsedRealtimeNanos())
            quietly { device.resume() }
            publish(running)
            persist(running, StoredWatchRunState.RECORDING)
        }

    suspend fun finish(reason: FinishReason = FinishReason.USER) =
        mutex.withLock {
            val running = engine ?: return@withLock
            complete(running.finish(device.elapsedRealtimeNanos(), reason))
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
            active = pending
            if (!continueRun) {
                // 중간 저장 지점에서 끝낸 것으로 둔다. 공백은 넣지 않는다.
                val tracking = restored.finish(resumeNanos, FinishReason.APP_EXIT).copy(endedAt = checkpoint.at)
                complete(tracking)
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
            run(restored, pending)
        }

    private fun run(
        running: WearRunEngine,
        stored: StoredWatchRun,
    ) {
        stopPreparing()
        engine = running
        active = stored
        lastCheckpointNanos = device.elapsedRealtimeNanos()
        publish(running)
        device.keepAlive(true)
        loop =
            scope.launch {
                launch { device.locations().collect { fix -> mutex.withLock { engine?.onLocation(fix) } } }
                launch { device.speeds().collect { (nanos, speed) -> mutex.withLock { engine?.onSpeed(nanos, speed) } } }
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
                            val paused = current.state == RunSessionState.PAUSED
                            persist(current, if (paused) StoredWatchRunState.PAUSED else StoredWatchRunState.RECORDING)
                        }
                    }
                }
            }
    }

    private suspend fun complete(tracking: Tracking) {
        loop?.cancel()
        loop = null
        engine = null
        quietly { device.end() }
        device.keepAlive(false)
        val base = active ?: return
        active = null
        // 파일이 읽기 실패로 지워졌어도 메모리 값으로 다시 저장한다.
        val current = store.get(base.runId) ?: base
        val completed = current.copy(state = StoredWatchRunState.COMPLETED, tracking = tracking, checkpoint = null)
        if (!store.save(completed)) logger.warning("워치 기록 완료 저장 실패")
        recompute()
        scope.launch { onFinished() }
    }

    private fun persist(
        running: WearRunEngine,
        state: StoredWatchRunState,
    ) {
        val base = active ?: return
        val nowNanos = device.elapsedRealtimeNanos()
        val current = store.get(base.runId) ?: base
        val saved = current.copy(state = state, tracking = running.current(), checkpoint = running.checkpoint(nowNanos))
        if (store.save(saved)) active = saved
    }

    private fun publish(running: WearRunEngine) {
        stateFlow.value = WearRunUiState.Running(running.snapshot, running.durationAxis)
    }

    /** phone ACK로 보관 기록이 바뀌었다. 달리는 중이 아니면 화면을 다시 계산한다. */
    suspend fun onTransferred() = mutex.withLock { recompute() }

    private suspend fun quietly(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warning("워치 센서 조작 실패: ${e.javaClass.simpleName}")
        }
    }

    private companion object {
        const val TICK_MS = 1_000L
        const val NANOS_PER_MS = 1_000_000L
        val logger: Logger = Logger.getLogger(WearRunController::class.java.name)
    }
}
