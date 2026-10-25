package com.learnrun.wear.connection

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.learnrun.core.data.watch.StoredWatchPrepStore
import com.learnrun.core.data.watch.WatchPrepReceiver
import com.learnrun.core.domain.watch.WatchCommandApplier
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.wear.sensor.WearExerciseSensor
import com.learnrun.wear.sensor.WearExerciseService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import com.learnrun.core.domain.common.SystemClock as DomainSystemClock

/**
 * 워치 프로세스 하나에 하나만 두는 PHONE_WATCH 실행 묶음(013 T017). 메시지 수신 서비스와 화면이 같은 router를 쓴다.
 *
 * - 받은 메시지는 [receive]로 큐에 넣고 도착 순서대로 하나씩 처리한다.
 * - 측정을 시작하면 송신을 먼저 구독하고 센서를 시작한다. 센서가 시작된 뒤에만 foreground service를 띄운다.
 *   서비스를 띄울 수 없으면(백그라운드 시작 제한) 측정은 계속하고 서비스 없이 보낸다.
 * - 종료하면 센서를 멈추고 송신과 서비스를 내린다.
 */
class WearWatchRuntime private constructor(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val applier = WatchCommandApplier()
    private val sensor = WearExerciseSensor(appContext)
    private val outbox = GmsWearPhoneOutbox(appContext)
    private val sender = WearLiveSender(outbox)
    private val queue = Channel<WatchMessage>(Channel.UNLIMITED)
    val prepReceiver = WatchPrepReceiver(StoredWatchPrepStore(appContext.filesDir), DomainSystemClock)

    private val router =
        WearMessageRouter(
            applier = applier,
            measurement = StreamingMeasurement(),
            outbox = outbox,
            clockSync = WearClockSync(SystemClock::elapsedRealtimeNanos),
            elapsedRealtimeNanos = SystemClock::elapsedRealtimeNanos,
            prepReceiver = prepReceiver,
        )

    init {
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
    }

    // 센서 세션 조작에 송신과 foreground service를 붙인다.
    private inner class StreamingMeasurement : WearMeasurement {
        private var streaming: Job? = null
        private var foreground = false

        override suspend fun start() {
            val runId = checkNotNull(applier.runId)
            streaming?.cancel()
            // 센서가 첫 값을 내기 전에 구독을 마친다.
            streaming = scope.launch(start = CoroutineStart.UNDISPATCHED) { sender.stream(runId, sensor.samples()) }
            try {
                sensor.start()
            } catch (e: Exception) {
                stopStreaming()
                throw e
            }
            foreground = startForeground()
        }

        override suspend fun pause() = sensor.pause()

        override suspend fun resume() = sensor.resume()

        override suspend fun end() {
            try {
                sensor.end()
            } finally {
                stopStreaming()
            }
        }

        private fun startForeground(): Boolean =
            try {
                WearExerciseService.start(appContext)
                true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }

        private fun stopStreaming() {
            streaming?.cancel()
            streaming = null
            if (foreground) WearExerciseService.stop(appContext)
            foreground = false
        }
    }

    companion object {
        @Volatile
        private var instance: WearWatchRuntime? = null

        fun get(context: Context): WearWatchRuntime =
            instance ?: synchronized(this) { instance ?: WearWatchRuntime(context).also { instance = it } }
    }
}
