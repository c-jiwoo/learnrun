package com.learnrun.feature.tracking.source

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.learnrun.core.domain.tracking.PressureAltitude
import com.learnrun.core.domain.tracking.PressureReadings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emptyFlow
import javax.inject.Inject

/**
 * 기압 고도(research 9절, T035). `TYPE_PRESSURE`가 있으면 표준 대기 기준 고도를 낸다.
 * 절대값은 날씨에 따라 틀리므로 엔진이 시작 GNSS 고도에 맞춘 상대 고도로 쓴다. 센서가 없으면 아무것도 내지 않는다.
 */
class BarometerSource
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : PressureReadings {
        private val sensors = context.getSystemService(SensorManager::class.java)
        private val pressure: Sensor? = sensors?.getDefaultSensor(Sensor.TYPE_PRESSURE)

        override val available: Boolean get() = pressure != null

        override fun readings(): Flow<PressureAltitude> {
            val sensor = pressure ?: return emptyFlow()
            return callbackFlow {
                val listener =
                    object : SensorEventListener {
                        override fun onSensorChanged(event: SensorEvent) {
                            val altitude = SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, event.values[0])
                            trySend(PressureAltitude(event.timestamp, altitude.toDouble()))
                        }

                        override fun onAccuracyChanged(
                            sensor: Sensor,
                            accuracy: Int,
                        ) = Unit
                    }
                sensors.registerListener(listener, sensor, SAMPLING_US)
                awaitClose { sensors.unregisterListener(listener) }
            }
        }

        private companion object {
            const val SAMPLING_US = 1_000_000
        }
    }
