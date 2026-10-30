package com.learnrun.wear.connection

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.learnrun.core.data.watch.StoredWatchPrepStore
import com.learnrun.core.data.watch.WatchLatencyTrace
import com.learnrun.core.data.watch.WatchPrepReceiver
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.watch.DeleteAccountData
import com.learnrun.core.domain.watch.WatchCommandApplier
import com.learnrun.core.domain.watch.WatchMessage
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
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.onEach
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
 * - 측정을 시작하면 송신을 먼저 구독하고 foreground service를 띄운 뒤 센서를 시작한다. 센서 시작이 실패하면 서비스를 내린다.
 *   서비스를 띄울 수 없으면(백그라운드 시작 제한) 측정은 계속하고 서비스 없이 보낸다.
 * - 종료하면 센서가 마지막 묶음까지 낸 뒤 송신이 남은 샘플을 보낼 때까지 기다리고 송신과 서비스를 내린다. 같은 운동 세션을 쓰는 워치만 GPS 준비는 측정 동안 멈췄다가 끝나면 다시 띄운다.
 * - foreground service는 휴대폰+워치 측정(심박), 워치만 달리기(심박·위치), GPS 준비(위치)가 함께 쓴다.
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
    private val sensor = WearExerciseSensor(appContext)
    private val outbox = GmsWearPhoneOutbox(appContext)
    private val buffer = BufferedWatchSampleStore(File(appContext.filesDir, BufferedWatchSampleStore.FILE_NAME))
    private val retry = WearRetrySender(outbox, buffer)
    private val sender = WearLiveSender(retry, WatchLatencyTrace.forBuild())
    val phoneWatchDisplay = PhoneWatchDisplay(SystemClock::elapsedRealtimeNanos)
    private val queue = Channel<WatchMessage>(Channel.UNLIMITED)
    private val measurement = StreamingMeasurement()
    private val prepStore = StoredWatchPrepStore(appContext.filesDir)
    val prepReceiver = WatchPrepReceiver(prepStore, DomainSystemClock)
    private val runStore = StoredWatchRunStore(File(appContext.filesDir, StoredWatchRunStore.DIRECTORY))
    private val transfer = WearRunTransferSender(outbox, runStore, DomainSystemClock)
    private val haptics = WearHaptics(appContext)
    private val foreground = ForegroundHolder()

    // 계정 삭제 요청으로 준비값·실시간 버퍼·미전송 WATCH 기록을 지운다(T047).
    // 지운 뒤 화면을 다시 계산해 지워진 기록 요약이 남지 않게 한다.
    // 측정 중(PHONE_WATCH 송신 또는 WATCH 단독 기록)이면 지우지 않고 미룬다.
    private val deletion =
        WearAccountDeletionHandler(
            prep = prepStore,
            buffer = buffer,
            clearRecords = { runStore.clear().also { runController.onTransferred() } },
            isMeasuring = { measurement.streamingRun != null || runController.isRunning },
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
            onDeleteAccount = deletion::handle,
            onRecordAck = { ack ->
                transfer.onAck(ack)
                runController.onTransferred()
            },
            // 워치만 준비값을 받으면 열린 화면이 바로 시작 화면(또는 권한 안내)으로 바뀌고 GPS 준비를 띄운다.
            onPrepStored = { runController.refresh() },
        )

    init {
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

    fun receive(message: WatchMessage) {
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

        override suspend fun prepare() = sensor.prepare()

        override suspend fun start() = sensor.startStandalone()

        override suspend fun pause() = sensor.pause()

        override suspend fun resume() = sensor.resume()

        override suspend fun end() = sensor.endStandalone()

        override fun elapsedRealtimeNanos(): Long = SystemClock.elapsedRealtimeNanos()

        override fun vibrate(haptic: WearHaptic) = haptics.vibrate(haptic)

        override fun keepAlive(on: Boolean) {
            foreground.hold(ForegroundUse.STANDALONE_RUN, on)
        }

        override fun keepLocating(on: Boolean) {
            foreground.hold(ForegroundUse.GPS_PREPARE, on)
        }
    }

    /** foreground service를 쓰는 이유. 이유마다 필요한 서비스 종류를 합쳐 한 서비스로 띄운다. */
    private enum class ForegroundUse(
        val types: Int,
    ) {
        PHONE_MEASUREMENT(WearExerciseService.TYPE_HEALTH),
        STANDALONE_RUN(WearExerciseService.TYPE_HEALTH or WearExerciseService.TYPE_LOCATION),
        GPS_PREPARE(WearExerciseService.TYPE_LOCATION),
    }

    // 측정·GPS 준비가 겹쳐도 서비스는 하나다. 마지막 이유가 빠질 때만 내린다.
    private inner class ForegroundHolder {
        private val uses = mutableSetOf<ForegroundUse>()
        private var startedTypes = 0

        /** 서비스를 띄우거나 종류를 바꿨으면 true다. 백그라운드 시작 제한으로 못 띄우면 false다. */
        @Synchronized
        fun hold(
            use: ForegroundUse,
            on: Boolean,
        ): Boolean {
            if (on) uses += use else uses -= use
            val types = uses.fold(0) { acc, it -> acc or it.types }
            if (types == startedTypes) return types != 0
            return if (types == 0) {
                WearExerciseService.stop(appContext, startedTypes)
                startedTypes = 0
                false
            } else {
                try {
                    WearExerciseService.start(appContext, types)
                    startedTypes = types
                    true
                } catch (e: Exception) {
                    // 서비스가 없어도 측정·준비는 이어 간다. 화면이 꺼지면 OS가 프로세스를 줄일 수 있다.
                    Log.w(TAG, "foreground service 시작 실패 use=$use types=$types: ${e.javaClass.simpleName}")
                    startedTypes != 0
                }
            }
        }
    }

    /** 보낸 packet 개수를 돌려준다. phone 메시지로 부른 재전송과 실패는 0이다. */
    private suspend fun WearRetrySender.flushQuietly(message: WatchMessage? = null): Int =
        try {
            val streaming = measurement.streamingRun
            if (message == null) {
                flush(streaming)
            } else {
                onPhoneMessage(message, streaming)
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
        private var streaming: Job? = null
        private var streamingRunId: RunId? = null

        /** 지금 측정을 보내는 run. 없으면 null이다. */
        val streamingRun: RunId?
            get() = streamingRunId.takeIf { streaming?.isActive == true }

        override suspend fun start() {
            val runId = checkNotNull(applier.runId)
            streaming?.cancel()
            streamingRunId = runId
            phoneWatchDisplay.start()
            // 센서가 첫 값을 내기 전에 구독을 마친다.
            // 센서 Flow는 세션이 끝나면 끝나므로 송신 Job도 남은 샘플을 다 보낸 뒤 스스로 끝난다.
            streaming =
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    val ticker =
                        launch {
                            while (isActive) {
                                delay(1_000)
                                phoneWatchDisplay.tick()
                            }
                        }
                    try {
                        sender.stream(runId, sensor.samples().onEach(phoneWatchDisplay::sample))
                    } finally {
                        ticker.cancel()
                    }
                }
            // 같은 운동 세션을 쓰는 워치만 GPS 준비를 먼저 멈춘다. 같은 번호의 워치만 준비값은 쓴 것으로 지운다.
            runController.onPhoneMeasurement(active = true, runId = runId)
            // 화면이 꺼져도 시작 직후부터 프로세스가 살아 있도록 운동을 시작하기 전에 서비스를 띄운다.
            foreground.hold(ForegroundUse.PHONE_MEASUREMENT, true)
            try {
                sensor.start()
            } catch (e: Exception) {
                stopStreaming()
                throw e
            }
        }

        override suspend fun pause() {
            sensor.pause()
            phoneWatchDisplay.pause(true)
        }

        override suspend fun resume() {
            sensor.resume()
            phoneWatchDisplay.pause(false)
        }

        // 센서가 밀린 값과 마지막 묶음까지 내고 샘플 Flow를 끝낸다. 송신 Job이 그 샘플을 버퍼에 남기고 보낼 때까지 기다린 뒤 내린다.
        // phone은 종료 확인을 기다리지 않고, 늦게 온 packet은 끝난 기록에 보충한다(WatchRetryCollector).
        override suspend fun end() {
            val job = streaming
            try {
                sensor.end()
            } finally {
                if (job != null && withTimeoutOrNull(DRAIN_TIMEOUT_MS) { job.join() } == null) {
                    Log.w(TAG, "종료 뒤 남은 샘플 송신이 ${DRAIN_TIMEOUT_MS}ms 안에 끝나지 않아 멈춤")
                }
                stopStreaming()
            }
        }

        private suspend fun stopStreaming() {
            streaming?.cancel()
            streaming = null
            streamingRunId = null
            phoneWatchDisplay.finish()
            scope.launch { if (retry.hasPending()) retry.flushQuietly() }
            foreground.hold(ForegroundUse.PHONE_MEASUREMENT, false)
            // 측정이 운동 세션을 끝내 GPS 준비 상태도 사라졌다. 남은 워치만 준비값이 있으면 다시 준비한다.
            runController.onPhoneMeasurement(active = false)
        }
    }

    companion object {
        private const val TAG = "WearWatchRuntime"
        private val logger = Logger.getLogger(WearWatchRuntime::class.java.name)
        private const val RETRY_INTERVAL_MS = 30_000L

        // 종료 뒤 남은 샘플을 버퍼에 넣고 보내는 데 기다리는 최대 시간(초안 값). 넘으면 남은 packet은 재전송이 맡는다.
        private const val DRAIN_TIMEOUT_MS = 10_000L

        /** 종료 뒤 가득 찬 묶음을 이어 보낼 때의 간격(초안 값). phone이 저장·ACK할 시간을 둔다. */
        private const val RETRY_BURST_INTERVAL_MS = 5_000L

        @Volatile
        private var instance: WearWatchRuntime? = null

        fun get(context: Context): WearWatchRuntime =
            instance ?: synchronized(this) { instance ?: WearWatchRuntime(context).also { instance = it } }
    }
}
