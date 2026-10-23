package com.learnrun.wear.connection

import android.content.Context
import android.os.SystemClock
import com.learnrun.core.domain.watch.WatchCommandApplier
import com.learnrun.wear.sensor.WearExerciseSensor
import com.learnrun.wear.sensor.WearExerciseService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 워치 프로세스 하나에 하나만 두는 PHONE_WATCH 실행 묶음(013 T017). 메시지 수신 서비스와 화면이 같은 router를 쓴다.
 * 측정을 시작하면 foreground service를 띄우고 센서 샘플을 phone으로 보내기 시작한다. 종료하면 둘 다 멈춘다.
 */
class WearWatchRuntime private constructor(
    context: Context,
) {
    private val appContext = context.applicationContext
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val applier = WatchCommandApplier()
    private val sensor = WearExerciseSensor(appContext)
    private val outbox = GmsWearPhoneOutbox(appContext)
    private val sender = WearLiveSender(outbox)

    val router =
        WearMessageRouter(
            applier = applier,
            measurement = StreamingMeasurement(),
            outbox = outbox,
            clockSync = WearClockSync(SystemClock::elapsedRealtimeNanos),
            elapsedRealtimeNanos = SystemClock::elapsedRealtimeNanos,
        )

    // 센서 세션 조작에 송신과 foreground service를 붙인다. 첫 샘플을 놓치지 않게 세션보다 먼저 구독한다.
    private inner class StreamingMeasurement : WearMeasurement {
        private var streaming: Job? = null

        override suspend fun start() {
            val runId = checkNotNull(applier.runId)
            WearExerciseService.start(appContext)
            streaming?.cancel()
            streaming = scope.launch { sender.stream(runId, sensor.samples()) }
            try {
                sensor.start()
            } catch (e: Exception) {
                stopStreaming()
                throw e
            }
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

        private fun stopStreaming() {
            streaming?.cancel()
            streaming = null
            WearExerciseService.stop(appContext)
        }
    }

    companion object {
        @Volatile
        private var instance: WearWatchRuntime? = null

        fun get(context: Context): WearWatchRuntime =
            instance ?: synchronized(this) { instance ?: WearWatchRuntime(context).also { instance = it } }
    }
}
