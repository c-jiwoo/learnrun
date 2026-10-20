package com.learnrun.core.domain.tracking

import kotlinx.coroutines.flow.Flow

/**
 * 센서 입력과 시각 port. 시간은 모두 [MonotonicClock.elapsedRealtimeNanos] 기준으로 잰다(FR-011, research 3절).
 * Android adapter는 feature:tracking·core:data에 있고, 테스트는 core:fixtures 재생 스트림을 쓴다.
 */
interface MonotonicClock {
    fun elapsedRealtimeNanos(): Long

    /** `Settings.Global.BOOT_COUNT`. 재부팅 뒤에는 elapsedRealtime이 0부터 다시 시작한다. */
    fun bootCount(): Int
}

/** FusedLocationProvider 위치 한 점. [speedMps]는 Doppler 속도이고 없으면 null이다. */
data class LocationFix(
    val elapsedRealtimeNanos: Long,
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double?,
    val accuracyMeters: Double,
    val speedMps: Double?,
)

/** `TYPE_STEP_COUNTER` 누적값. 부팅 뒤 누적이라 시작 값을 기준점으로 뺀다. */
data class StepReading(
    val elapsedRealtimeNanos: Long,
    val totalSteps: Double,
)

/** 기압 상대 고도(m). 시작 GNSS 고도 기준으로 맞춘 값이다. */
data class PressureAltitude(
    val elapsedRealtimeNanos: Long,
    val altitudeMeters: Double,
)

/** 위치 수신 상태. 위치 서비스가 꺼지면 [LocationAvailability.OFF]다(FR-008). */
enum class LocationAvailability {
    AVAILABLE,
    OFF,
}

internal const val NANOS_PER_MS = 1_000_000L

fun nanosToMs(nanos: Long): Long = nanos / NANOS_PER_MS

/**
 * 1Hz 위치 수신 port(research 2절). 구현은 core:data `FusedLocationSource`다. 005 날씨 위치 조회도 같은 구현을 쓴다.
 * 구독하는 동안만 위치를 받는다. 위치 권한이 없으면 아무것도 내지 않는다.
 */
interface LocationUpdates {
    fun fixes(): Flow<LocationFix>

    /** 위치 서비스 켜짐·꺼짐. 구독하면 지금 상태를 먼저 낸다. */
    fun availability(): Flow<LocationAvailability>
}
