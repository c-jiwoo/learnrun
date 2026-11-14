package com.learnrun.wear.connection

import android.content.Context
import android.location.LocationManager
import android.os.SystemClock
import android.util.Log
import com.learnrun.core.data.watch.StoredWatchPrepStore
import com.learnrun.core.data.watch.WatchLatencyTrace
import com.learnrun.core.data.watch.WatchPrepReceiver
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.tracking.CadenceDiagnostics
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.watch.DeleteAccountData
import com.learnrun.core.domain.watch.WatchCommandApplier
import com.learnrun.core.domain.watch.WatchMeasurementStarter
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.domain.watch.WatchRunDisplaySnapshot
import com.learnrun.core.domain.watch.WatchRunRecordAck
import com.learnrun.wear.run.PhoneWatchDisplay
import com.learnrun.wear.run.WearHaptic
import com.learnrun.wear.run.WearRunController
import com.learnrun.wear.run.WearRunDevice
import com.learnrun.wear.sensor.WearExerciseSensor
import com.learnrun.wear.sensor.WearExerciseService
import com.learnrun.wear.sensor.WearGpsState
import com.learnrun.wear.sensor.WearSensorSample
import com.learnrun.wear.storage.BufferedWatchSampleStore
import com.learnrun.wear.storage.StoredWatchRunStore
import com.learnrun.wear.storage.WearAccountDeletionHandler
import com.learnrun.wear.ui.WearHaptics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.logging.Logger
import com.learnrun.core.domain.common.SystemClock as DomainSystemClock

/**
 * 워치 프로세스 하나에 하나만 두는 PHONE_WATCH 실행 묶음(013 T017). 메시지 수신 서비스와 화면이 같은 router를 쓴다.
 *
 * - 받은 메시지는 [receive]로 큐에 넣고 도착 순서대로 하나씩 처리한다.
 * - PHONE_WATCH는 준비 정리·송신 구독·서비스 승격 확인·센서 시작을 모두 마친 뒤 ACK한다.
 *   시작 실패는 자원을 정리하고 실패 화면에 남긴다. GPS 준비와 심박 신선도 정책은 여기서 바꾸지 않는다.
 * - 종료하면 센서가 마지막 묶음까지 낸 뒤(5초 안) 남은 샘플 전송은 큐 밖에서 이어 가고([PhoneWatchStream]), 끝나면 서비스를 내린다.
 * - 보낸 packet은 phone ACK까지 버퍼에 남긴다. phone 메시지를 받을 때, [RETRY_INTERVAL_MS]마다, 측정을 끝낼 때 남은 packet을
 *   다시 보낸다(US3). 측정 중인 run은 보내기에 실패한 packet만 다시 보내 이미 phone에 간 packet을 반복 전송하지 않는다.
 *   측정이 끝난 뒤 한 묶음을 다 보냈으면 다음 묶음은 [RETRY_BURST_INTERVAL_MS] 뒤에 이어 보낸다.
 */
class WearWatchRuntime private constructor(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val applier = WatchCommandApplier()
    private val foregroundLeases =
        ForegroundLeases(
            start = { types -> WearExerciseService.startAndAwait(appContext, types) },
            stop = { types -> WearExerciseService.stop(appContext, types) },
        )
    private val outbox = GmsWearPhoneOutbox(appContext)
    private val buffer = BufferedWatchSampleStore(File(appContext.filesDir, BufferedWatchSampleStore.FILE_NAME))
    private val latencyTrace = WatchLatencyTrace.forBuild()
    private val sensor = WearExerciseSensor(appContext, latencyTrace)
    private val retry = WearRetrySender(outbox, buffer, latencyTrace)
    private val sender = WearLiveSender(retry, latencyTrace)
    val phoneWatchDisplay = PhoneWatchDisplay(SystemClock::elapsedRealtimeNanos)
    private val queue = Channel<WatchMessage>(Channel.UNLIMITED)
    private val measurement = StreamingMeasurement()
    private val prepStore = StoredWatchPrepStore(appContext.filesDir)
    val prepReceiver = WatchPrepReceiver(prepStore, DomainSystemClock)
    private val prepRevision = MutableStateFlow(0L)

    /** 화면이 열려 있을 때만 관찰한다. 닫힌 동안의 수신도 다음 진입에서 최신 저장값을 읽게 한다. */
    val preparationChanges: StateFlow<Long> = prepRevision.asStateFlow()
    private val runStore = StoredWatchRunStore(File(appContext.filesDir, StoredWatchRunStore.DIRECTORY))
    private val transfer = WearRunTransferSender(outbox, runStore, DomainSystemClock)
    private val haptics = WearHaptics(appContext)

    // 계정 삭제 요청으로 준비값·실시간 버퍼·미전송 WATCH 기록을 지운다(T047).
    // 지운 뒤 화면을 다시 계산해 지워진 기록 요약이 남지 않게 한다.
    // 측정 중(PHONE_WATCH 송신 또는 WATCH 단독 기록)이면 지우지 않고 미룬다.
    private val deletion =
        WearAccountDeletionHandler(
            prep = prepStore,
            buffer = buffer,
            clearRecords = { runStore.clear().also { runController.onTransferred() } },
            isMeasuring = { measurement.isBusy || runController.isRunning },
        )

    /** WATCH 단독 달리기(US6). 화면이 상태를 구독하고 조작을 넘긴다. */
    val runController: WearRunController =
        WearRunController(
            prepReceiver = prepReceiver,
            store = runStore,
            device = StandaloneDevice(),
            clock = DomainSystemClock as Clock,
            scope = scope,
            onFinished = { transfer.flushQuietly(force = true) },
            cadenceDiagnostics = {
                CadenceDiagnostics { message ->
                    if (Log.isLoggable(CADENCE_TRACE_TAG, Log.DEBUG)) Log.d(CADENCE_TRACE_TAG, "mode=WATCH $message")
                }
            },
        )

    private val router =
        WearMessageRouter(
            applier = applier,
            measurement = measurement,
            outbox = outbox,
            clockSync = WearClockSync(SystemClock::elapsedRealtimeNanos),
            elapsedRealtimeNanos = SystemClock::elapsedRealtimeNanos,
            onPacketAck = retry::onAck,
            prepReceiver = prepReceiver,
            canReceivePrep = { !runController.isRunning && phoneWatchDisplay.state.value == null },
            onPrepStored = {
                phoneWatchDisplay.clearFailure()
                prepRevision.update { it + 1 }
            },
            onStartAckDelivered = phoneWatchDisplay::startAckDelivered,
            onDeleteAccount = deletion::handle,
            onAccountState = { runController.onAccountState(it.ownerId) },
            onPrepCancel = { runController.cancelPrep(it.runId) },
            onRecordAck = { ack ->
                transfer.onAck(ack)
                runController.onTransferred()
            },
        )

    init {
        // 워치만 복구 질문이 남아 있으면 그 운동이 사용자 기록일 수 있어, 휴대폰+워치 시작 실패를 고치려고 끝내지 않는다.
        sensor.canEndLingeringExercise = { !runController.hasPendingRecovery() }
        // 종료 후에도 미확인 packet은 다음 주기에 보낸다. 마지막 ACK나 연결이 끊겨도 다음 묶음을 전송할 수 있다.
        scope.launch {
            var interval = RETRY_INTERVAL_MS
            while (isActive) {
                delay(interval)
                val sent = if (retry.hasPending()) retry.flushQuietly() else 0
                if (transfer.hasPending()) transfer.flushQuietly()
                val burst = sent == WearRetrySender.RETRY_BATCH_SIZE && measurement.streamingRun == null
                interval = if (burst) RETRY_BURST_INTERVAL_MS else RETRY_INTERVAL_MS
            }
        }
        // 메시지 하나가 실패해도 큐 소비는 멈추지 않는다. 멈추면 이후 FINISH까지 처리하지 못한다.
        scope.launch {
            for (message in queue) {
                try {
                    router.onMessage(message)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("WearWatchRuntime", "워치 메시지 처리 실패", e)
                }
            }
        }
    }

    @Volatile
    private var screenVisible = false

    /**
     * 워치 화면이 보이기 시작하거나 가려졌다. GPS 준비(위치 종류 서비스)는 보일 때만 시작한다.
     * 보이기 시작하면 화면의 RESUMED 구독이 [WearRunController.refresh]를 불러 미뤄 둔 준비를 시작한다.
     */
    fun onScreenVisible(visible: Boolean) {
        if (screenVisible != visible) latencyTrace.screen(visible)
        screenVisible = visible
    }

    fun receive(message: WatchMessage) {
        // 표시는 최신 값만 즉시 반영한다. 명령 큐·센서 재전송·종료 기록 송신을 매초 깨우지 않는다.
        if (message is WatchRunDisplaySnapshot) {
            phoneWatchDisplay.update(message)
            return
        }
        queue.trySend(message)
        // phone에서 메시지가 왔으면 연결된 것이다. 끊긴 동안 남은 packet을 보낸다. 계정 삭제 요청은 지울 데이터라 보내지 않는다.
        if (message is DeleteAccountData) return
        scope.launch {
            retry.flushQuietly(message)
            if (message !is WatchRunRecordAck && transfer.hasPending()) transfer.flushQuietly()
        }
    }

    private suspend fun WearRunTransferSender.flushQuietly(force: Boolean = false) {
        try {
            flush(force)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warning("워치 기록 전송 실패: ${e.javaClass.simpleName}")
        }
    }

    // WATCH 단독 달리기가 쓰는 센서·시계·서비스.
    private inner class StandaloneDevice : WearRunDevice {
        override val gpsState: StateFlow<WearGpsState> get() = sensor.gpsState

        override fun locations(): Flow<LocationFix> = sensor.locations()

        override fun samples(): Flow<WearSensorSample> = sensor.samples()

        override fun speeds(): Flow<Pair<Long, Double>> = sensor.speeds()

        override fun hasLocationPermission(): Boolean = WearStatusPublisher.hasLocationPermission(appContext)

        override fun isLocationEnabled(): Boolean = appContext.getSystemService(LocationManager::class.java).isLocationEnabled

        override suspend fun prepare() = sensor.prepare()

        override suspend fun start() = sensor.startStandalone()

        override suspend fun pause() = sensor.pause()

        override suspend fun resume() = sensor.resume()

        override suspend fun end() = sensor.endStandalone()

        override fun elapsedRealtimeNanos(): Long = SystemClock.elapsedRealtimeNanos()

        override fun vibrate(haptic: WearHaptic) = haptics.vibrate(haptic)

        override suspend fun keepAlive(on: Boolean) {
            val types = WearExerciseService.TYPE_HEALTH or WearExerciseService.TYPE_LOCATION
            if (on) foregroundLeases.acquire(types) else foregroundLeases.release(types)
        }

        override fun isScreenVisible(): Boolean = screenVisible

        override suspend fun keepLocating(on: Boolean) {
            if (on) {
                foregroundLeases.acquire(
                    WearExerciseService.TYPE_LOCATION,
                )
            } else {
                foregroundLeases.release(WearExerciseService.TYPE_LOCATION)
            }
        }
    }

    /** 보낸 packet 개수를 돌려준다. phone 메시지로 부른 재전송과 실패는 0이다. */
    private suspend fun WearRetrySender.flushQuietly(message: WatchMessage? = null): Int =
        try {
            // 측정 중이거나 끝난 뒤 남은 샘플을 아직 보내는 run은 실패한 packet만 다시 보내 버퍼 전체를 반복 전송하지 않는다.
            val sending = measurement.sendingRuns
            if (message == null) {
                flush(sending)
            } else {
                onPhoneMessage(message, sending)
                0
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warning("워치 packet 재전송 실패: ${e.javaClass.simpleName}")
            0
        }

    // 센서 세션 조작에 송신과 foreground service를 붙인다.
    private inner class StreamingMeasurement : WearMeasurement {
        private val stream = PhoneWatchStream(scope, sender, phoneWatchDisplay)
        private var foreground = false

        /** 지금 측정을 보내는 run. 없으면 null이다. */
        val streamingRun: RunId?
            get() = stream.streamingRun

        /** 측정 중이거나 끝난 run의 남은 샘플을 아직 보내는 중이면 true다. */
        val isBusy: Boolean
            get() = stream.isBusy

        val sendingRuns: Set<RunId>
            get() = stream.sendingRuns

        private fun starter(
            maxHeartRateBpm: Int?,
            deadlineNanos: Long,
        ) = WearStartCoordinator(
            prepare = { onAcquired -> preparePhoneWatch(onAcquired, maxHeartRateBpm) },
            startForeground = {
                foregroundLeases.acquire(WearExerciseService.TYPE_HEALTH)
                foreground = true
            },
            startSensors = { sensor.start(deadlineNanos) },
            cleanup = {
                try {
                    if (withTimeoutOrNull(SENSOR_CLEANUP_TIMEOUT_MS) {
                            sensor.end()
                            true
                        } != true
                    ) {
                        logger.warning("시작 실패 후 센서 종료 확인 시간 초과")
                    }
                } finally {
                    stopStreaming()
                }
            },
            onFailure = { reason ->
                if (!runController.isRunning) phoneWatchDisplay.fail(reason)
            },
        )

        override suspend fun start() = start(maxHeartRateBpm = null)

        // 휴대폰은 시작 확인을 10초 기다린다. 센서가 남은 운동을 끝내고 다시 시도할지 이 시한으로 정한다.
        override suspend fun start(maxHeartRateBpm: Int?) =
            starter(
                maxHeartRateBpm,
                SystemClock.elapsedRealtimeNanos() + WatchMeasurementStarter.START_TIMEOUT.toNanos(),
            ).start()

        private suspend fun preparePhoneWatch(
            onAcquired: () -> Unit,
            maxHeartRateBpm: Int?,
        ) {
            if (!WearStatusPublisher(appContext).hasExercisePermission()) {
                throw SecurityException("워치 심박·운동 권한 없음")
            }
            check(runController.enterPhoneWatch() is DomainResult.Success) { "기존 워치 준비를 정리하지 못했다" }
            onAcquired()
            val runId = checkNotNull(applier.runId)
            phoneWatchDisplay.start(maxHeartRateBpm, runId)
            // 센서가 첫 값을 내기 전에 구독을 마친다.
            stream.start(runId, sensor.samples())
        }

        override suspend fun pause() {
            sensor.pause()
            phoneWatchDisplay.pause(true)
        }

        override suspend fun resume() {
            sensor.resume()
            phoneWatchDisplay.pause(false)
        }

        // 센서가 밀린 값과 마지막 묶음까지 내고 샘플 Flow를 끝낸다(5초 안). 남은 샘플 전송은 큐 밖에서 이어 가므로
        // 종료 직후 새 시작도 바로 처리한다. 서비스는 남은 전송이 끝난 뒤 내린다.
        // phone은 종료 확인을 기다리지 않고, 늦게 온 packet은 끝난 기록에 보충한다(WatchRetryCollector).
        override suspend fun end() {
            try {
                sensor.end()
            } finally {
                val held = foreground
                foreground = false
                runController.leavePhoneWatch()
                phoneWatchDisplay.finish()
                stream.finish {
                    if (retry.hasPending()) retry.flushQuietly()
                    if (held) foregroundLeases.release(WearExerciseService.TYPE_HEALTH)
                }
            }
        }

        // 시작 실패 정리. 보낼 샘플이 없으므로 바로 내린다.
        private suspend fun stopStreaming() {
            stream.stopNow()
            runController.leavePhoneWatch()
            phoneWatchDisplay.finish()
            scope.launch { if (retry.hasPending()) retry.flushQuietly() }
            val held = foreground
            foreground = false
            if (held) foregroundLeases.release(WearExerciseService.TYPE_HEALTH)
        }
    }

    companion object {
        private const val CADENCE_TRACE_TAG = "CadenceTrace"

        private val logger = Logger.getLogger(WearWatchRuntime::class.java.name)
        private const val RETRY_INTERVAL_MS = 30_000L

        // 시작 실패 시 센서 정리 요청이 후속 FINISH·재시도를 영구히 막지 않게 하는 잠정 상한이다.
        private const val SENSOR_CLEANUP_TIMEOUT_MS = 5_000L

        /** 종료 뒤 가득 찬 묶음을 이어 보낼 때의 간격(초안 값). phone이 저장·ACK할 시간을 둔다. */
        private const val RETRY_BURST_INTERVAL_MS = 5_000L

        @Volatile
        private var instance: WearWatchRuntime? = null

        fun get(context: Context): WearWatchRuntime =
            instance ?: synchronized(this) { instance ?: WearWatchRuntime(context).also { instance = it } }
    }
}
