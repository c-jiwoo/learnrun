package com.learnrun.feature.tracking.source

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.learnrun.core.domain.tracking.StepReading
import com.learnrun.core.domain.tracking.StepReadings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emptyFlow
import javax.inject.Inject

/**
 * 휴대폰 걸음 카운터(research 10절, T053). `TYPE_STEP_COUNTER`를 배치 지연 없이(maxReportLatencyUs=0) 받는다.
 * 값은 부팅 뒤 누적이라 엔진이 시작 값을 기준점(`stepCounterBase`)으로 뺀다.
 * 센서가 없거나 동작·피트니스 권한(Android 10+)이 없으면 [available]이 false이고 아무것도 내지 않는다.
 */
class StepCounterSource
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : StepReadings {
        private val sensors = context.getSystemService(SensorManager::class.java)
        private val counter: Sensor? = sensors?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)

        override val available: Boolean get() = counter != null && permitted()

        override fun readings(): Flow<StepReading> {
            val sensor = counter?.takeIf { permitted() } ?: return emptyFlow()
            return callbackFlow {
                val listener =
                    object : SensorEventListener {
                        override fun onSensorChanged(event: SensorEvent) {
                            // event.timestamp는 elapsedRealtimeNanos 기준이다.
                            trySend(StepReading(event.timestamp, event.values[0].toDouble()))
                        }

                        override fun onAccuracyChanged(
                            sensor: Sensor,
                            accuracy: Int,
                        ) = Unit
                    }
                sensors.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL, 0)
                awaitClose { sensors.unregisterListener(listener) }
            }
        }

        private fun permitted(): Boolean =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED
    }
