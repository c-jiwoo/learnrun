package com.learnrun.core.domain.tracking

import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.WeatherHour
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * 센서 입력과 시각 port. 시간은 모두 [MonotonicClock.elapsedRealtimeNanos] 기준으로 잰다(FR-011, research 3절).
 * Android adapter는 feature:tracking·core:data에 있고, 테스트는 core:fixtures 재생 스트림을 쓴다.
 */
interface MonotonicClock {
    fun elapsedRealtimeNanos(): Long

    /** `Settings.Global.BOOT_COUNT`. 재부팅 뒤에는 elapsedRealtime이 0부터 다시 시작한다. */
    fun bootCount(): Int
}

/**
 * FusedLocationProvider 위치 한 점. [speedMps]는 Doppler 속도이고 없으면 null이다.
 * [speedAccuracyMps]는 그 속도의 정확도 추정(1시그마, m/s)이다. 기기가 주지 않으면 null이다.
 */
data class LocationFix(
    val elapsedRealtimeNanos: Long,
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double?,
    val accuracyMeters: Double,
    val speedMps: Double?,
    val speedAccuracyMps: Double? = null,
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
 * 구독하는 동안만 위치를 받는다. 위치 권한·요청 등록 실패는 Flow 예외로 전달한다.
 */
interface LocationUpdates {
    fun fixes(): Flow<LocationFix> = fixes {}

    /** 해당 구독의 OS 위치 요청 등록 성공 후 한 번 호출한다. 첫 fix 수신이나 다른 구독의 등록으로 대신하지 않는다. */
    fun fixes(onRegistered: () -> Unit): Flow<LocationFix>

    /** 위치 서비스 켜짐·꺼짐. 구독하면 지금 상태를 먼저 낸다. */
    fun availability(): Flow<LocationAvailability>
}

/** 휴대폰 걸음 센서 port. 구현은 feature:tracking `StepCounterSource`다. 015 시뮬레이터가 가상 값으로 바꿀 수 있게 port로 뺐다. */
interface StepReadings {
    /** 센서가 있고 활동 인식 권한이 있으면 true. false면 휴대폰 케이던스를 쓰지 않는다. */
    val available: Boolean

    fun readings(): Flow<StepReading>
}

/** 기압 고도 port. 구현은 feature:tracking `BarometerSource`다. */
interface PressureReadings {
    val available: Boolean

    fun readings(): Flow<PressureAltitude>
}

/**
 * 달리는 중 바뀌는 바람 입력 port. 운영은 시작 때 받은 날씨(`RunContext.weather`)만 쓰므로 아무것도 내지 않는다.
 * 015 시뮬레이터가 코스 구간 바람을 넣을 때 쓴다.
 */
interface WeatherUpdates {
    fun updates(): Flow<List<WeatherHour>>

    companion object {
        /** 운영 기본값. 시작 날씨만 쓴다. */
        val NONE: WeatherUpdates =
            object : WeatherUpdates {
                override fun updates(): Flow<List<WeatherHour>> = emptyFlow()
            }
    }
}

/** 휴대폰 배터리 잔량(0~100%) port. 구현은 `ACTION_BATTERY_CHANGED` 브로드캐스트다. */
interface BatteryLevels {
    fun levels(): Flow<Int>
}

/** 워치(013)가 실시간으로 보내는 값 한 묶음. 최근 5초 안 값만 쓴다. */
data class WatchLiveSample(
    val elapsedRealtimeNanos: Long,
    val cadenceSpm: Double?,
    val heartRateBpm: Int?,
    val trusted: Boolean = true,
)

/**
 * 휴대폰+워치 달리기의 워치 실시간 값 port. 구현은 013 `WatchLiveDataSource`가 한다(006 tasks.md 다른 spec 연동).
 * 013 구현 전에는 주입되지 않아 006은 빈 Flow로 둔다.
 */
interface WatchLiveData {
    fun samples(runId: RunId): Flow<WatchLiveSample>
}
