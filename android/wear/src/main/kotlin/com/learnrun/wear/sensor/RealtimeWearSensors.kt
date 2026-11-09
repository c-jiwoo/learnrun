package com.learnrun.wear.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import com.learnrun.core.domain.watch.HeartRatePolicy
import kotlin.math.roundToInt

internal interface RealtimeSensorSource {
    fun start(emit: (WearSensorSample) -> Unit)

    fun stop()
}

/**
 * 심박 센서에 배치 지연 0을 요청해 직접 읽는다. GPS와 운동 상태는 Health Services가 담당한다.
 * 비 wake-up 센서 전달을 위해 측정 중에만 CPU를 유지한다. 배터리 비용은 추가 실기기 검증이 필요하다.
 */
internal class RealtimeWearSensors(
    context: Context,
) : RealtimeSensorSource {
    private val sensors = context.applicationContext.getSystemService(SensorManager::class.java)
    private val power = context.applicationContext.getSystemService(PowerManager::class.java)
    private var listener: SensorEventListener? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var timeoutCleanup: Runnable? = null
    private val handler = Handler(Looper.getMainLooper())
    private val serviceCleanup: () -> Unit = { stop() }

    @Synchronized
    override fun start(emit: (WearSensorSample) -> Unit) {
        stop()
        val heart = sensors.getDefaultSensor(Sensor.TYPE_HEART_RATE, false)
        if (heart == null) {
            Log.w("WearRealtimeSensors", "직접 심박 센서 미지원, Health Services 수집 유지")
            return
        }
        val registered =
            object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    synchronized(this@RealtimeWearSensors) {
                        if (listener !== this || event.sensor.type != Sensor.TYPE_HEART_RATE) return
                        val bpm = event.values[0].roundToInt()
                        val trusted = directHeartRateTrusted(bpm, event.accuracy)
                        emit(WearSensorSample(event.timestamp, bpm.takeIf { it > 0 }, null, trusted))
                        if (Log.isLoggable(CADENCE_TRACE_TAG, Log.DEBUG)) {
                            Log.d(
                                CADENCE_TRACE_TAG,
                                "stage=direct_sensor type=${event.sensor.type} ageMs=${(SystemClock.elapsedRealtimeNanos() - event.timestamp) / 1_000_000} interactive=${power.isInteractive} wakeHeld=${wakeLock?.isHeld == true}",
                            )
                        }
                    }
                }

                override fun onAccuracyChanged(
                    sensor: Sensor?,
                    accuracy: Int,
                ) = Unit
            }
        listener = registered
        try {
            wakeLock =
                power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LearnRun:RealtimeSensors").apply {
                    setReferenceCounted(false)
                    // 비정상 종료에 대비한 잠정 상한. 정상 경로에서는 일시정지·종료·서비스 해제 때 푼다.
                    acquire(MAX_LOCK_MS)
                }
            WearExerciseService.sensorCleanups.add(serviceCleanup)
            check(sensors.registerListener(registered, heart, SensorManager.SENSOR_DELAY_NORMAL, 0, handler)) { "직접 심박 센서 등록 실패" }
            val expiry =
                Runnable {
                    synchronized(this@RealtimeWearSensors) {
                        if (listener === registered) {
                            Log.w("WearRealtimeSensors", "직접 심박 CPU 유지 상한 도달, 수집을 정리하고 Health Services로 복귀")
                            try {
                                stop()
                            } catch (error: Exception) {
                                Log.w("WearRealtimeSensors", "CPU 유지 상한 뒤 직접 센서 해제 실패", error)
                            }
                        }
                    }
                }
            timeoutCleanup = expiry
            check(handler.postDelayed(expiry, MAX_LOCK_MS)) { "직접 심박 정리 예약 실패" }
            Log.i("WearRealtimeSensors", "직접 심박 수집 시작")
        } catch (error: Exception) {
            stop()
            throw error
        }
    }

    @Synchronized
    override fun stop() {
        val old = listener
        listener = null
        timeoutCleanup?.let(handler::removeCallbacks)
        timeoutCleanup = null
        try {
            if (old != null) sensors.unregisterListener(old)
        } finally {
            val held = wakeLock
            wakeLock = null
            try {
                held?.let { if (it.isHeld) it.release() }
            } finally {
                WearExerciseService.sensorCleanups.remove(serviceCleanup)
            }
        }
    }

    private companion object {
        const val CADENCE_TRACE_TAG = "CadenceTrace"

        // 비정상 종료에 대비한 잠정 상한. 장시간 사용 시 배터리 검증이 필요하다.
        const val MAX_LOCK_MS = 2 * 60 * 60 * 1_000L
    }
}

/** 직접 센서도 접촉 없음(-1)·신뢰 불가(0)를 Health Services와 같이 신뢰하지 않는다. */
internal fun directHeartRateTrusted(
    bpm: Int,
    accuracy: Int,
): Boolean = HeartRatePolicy.isTrusted(bpm, accuracy >= SensorManager.SENSOR_STATUS_ACCURACY_LOW)
