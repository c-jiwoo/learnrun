package com.learnrun.core.data.location

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.Location
import android.location.LocationManager
import android.os.HandlerThread
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.learnrun.core.domain.tracking.LocationAvailability
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.LocationUpdates
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import javax.inject.Inject
import javax.inject.Singleton

/**
 * FusedLocationProvider 1Hz 위치(006 research 2절, T034). `PRIORITY_HIGH_ACCURACY` 1초, 배치 지연 없음.
 * 구독마다 위치 콜백 전용 HandlerThread를 두어 화면 스레드가 막혀도 점이 밀리지 않게 한다.
 * 위치 서비스 꺼짐은 `PROVIDERS_CHANGED_ACTION`과 `LocationManager.isLocationEnabled`로 본다(research 14절).
 */
@Singleton
class FusedLocationSource
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : LocationUpdates {
        private val client = LocationServices.getFusedLocationProviderClient(context)
        private val locationManager = context.getSystemService(LocationManager::class.java)

        // 위치 권한은 006 시작 전(001 권한 흐름)과 복구 때 확인한다. 권한이 없으면 FLP가 SecurityException을 던져 Flow가 끝난다.
        @SuppressLint("MissingPermission")
        override fun fixes(onRegistered: () -> Unit): Flow<LocationFix> =
            callbackFlow {
                val thread = HandlerThread("run-location").apply { start() }
                val callback =
                    object : LocationCallback() {
                        override fun onLocationResult(result: LocationResult) {
                            result.locations.forEach { trySend(it.toFix()) }
                        }
                    }
                val request =
                    LocationRequest
                        .Builder(Priority.PRIORITY_HIGH_ACCURACY, INTERVAL_MS)
                        .setMinUpdateIntervalMillis(INTERVAL_MS)
                        .setMaxUpdateDelayMillis(0)
                        .setWaitForAccurateLocation(false)
                        .build()
                // Task 성공이 실제 등록 ack다. Flow 구독 시작이나 첫 좌표 수신으로 대체하지 않는다.
                try {
                    client
                        .requestLocationUpdates(request, callback, thread.looper)
                        .addOnSuccessListener {
                            if (isClosedForSend) client.removeLocationUpdates(callback) else onRegistered()
                        }.addOnFailureListener { close(it) }
                        .addOnCanceledListener { close(IllegalStateException("Location registration cancelled")) }
                } catch (error: Exception) {
                    close(error)
                }
                awaitClose {
                    client.removeLocationUpdates(callback)
                    thread.quitSafely()
                }
            }

        override fun availability(): Flow<LocationAvailability> =
            callbackFlow {
                fun current() = if (locationManager.isLocationEnabled) LocationAvailability.AVAILABLE else LocationAvailability.OFF
                val receiver =
                    object : BroadcastReceiver() {
                        override fun onReceive(
                            context: Context,
                            intent: Intent,
                        ) {
                            trySend(current())
                        }
                    }
                trySend(current())
                ContextCompat.registerReceiver(
                    context,
                    receiver,
                    IntentFilter(LocationManager.PROVIDERS_CHANGED_ACTION),
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
                awaitClose { context.unregisterReceiver(receiver) }
            }.distinctUntilChanged()

        private companion object {
            const val INTERVAL_MS = 1_000L
            const val UNKNOWN_ACCURACY_M = 999.0
        }

        private fun Location.toFix(): LocationFix =
            LocationFix(
                elapsedRealtimeNanos = elapsedRealtimeNanos,
                latitude = latitude,
                longitude = longitude,
                altitudeMeters = if (hasAltitude()) altitude else null,
                accuracyMeters = if (hasAccuracy()) accuracy.toDouble() else UNKNOWN_ACCURACY_M,
                speedMps = if (hasSpeed()) speed.toDouble() else null,
                speedAccuracyMps = if (hasSpeedAccuracy()) speedAccuracyMetersPerSecond.toDouble() else null,
            )
    }
