package com.learnrun.wear.sensor

import android.content.Context
import android.util.Log
import androidx.health.services.client.ExerciseUpdateCallback
import androidx.health.services.client.HealthServices
import androidx.health.services.client.data.Availability
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.ExerciseLapSummary
import androidx.health.services.client.data.ExerciseType
import androidx.health.services.client.data.ExerciseUpdate
import androidx.health.services.client.data.HeartRateAccuracy
import androidx.health.services.client.data.LocationAccuracy
import androidx.health.services.client.data.LocationAvailability
import androidx.health.services.client.data.SampleDataPoint
import androidx.health.services.client.data.WarmUpConfig
import androidx.health.services.client.endExercise
import androidx.health.services.client.pauseExercise
import androidx.health.services.client.resumeExercise
import androidx.health.services.client.startExercise
import com.google.common.util.concurrent.ListenableFuture
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.domain.watch.HeartRatePolicy
import com.learnrun.wear.connection.WearMeasurement
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt

/** 워치가 잰 값 하나. 시각은 워치 부팅 기준 단조 시각(ns)이고 phone 보정 전 값이다. */
data class WearSensorSample(
    val elapsedRealtimeNanos: Long,
    val heartRateBpm: Int?,
    val cadenceSpm: Double?,
    val trusted: Boolean,
)

/** 워치 GPS 상태(013 US6-2). 005와 같은 기준으로 위치가 잡혀야 시작 버튼이 켜진다. */
enum class WearGpsState {
    SEARCHING,

    // 60초 넘게 찾고 있다(005 FR-020). 센서는 내지 않고 시작 화면 controller가 SEARCHING을 바꿔 낸다.
    SEARCHING_SLOW,
    READY,

    // GPS를 쓸 수 없거나 준비 등록이 실패했다. 화면을 다시 열면 준비를 다시 띄운다.
    UNAVAILABLE,
}

/**
 * Health Services 운동 세션으로 심박·케이던스를 받는다(013 T015, research 6절).
 *
 * - PHONE_WATCH에서는 위치를 phone이 재므로 GPS를 켜지 않는다. 자동 일시정지도 phone 명령을 따른다.
 * - WATCH 단독(US6)은 [prepare]로 GPS를 먼저 잡고 [startStandalone]으로 위치·속도까지 받는다. 위치는 [locations]로 낸다.
 * - 심박과 케이던스는 서로 다른 시각에 들어오므로 데이터 포인트마다 샘플 하나를 낸다. 없는 값은 null이다.
 * - 0 이하 심박은 측정 실패로 비운다. 양수 중 센서 신뢰 불가·접촉 없음이거나 30~230bpm 밖이면 trusted=false로 남긴다(FR-013).
 * - 시작·일시정지·재개·종료는 phone 명령을 받은 router가 부른다.
 */
class WearExerciseSensor(
    context: Context,
) : WearMeasurement {
    private val client = HealthServices.getClient(context.applicationContext).exerciseClient

    private val updates = MutableSharedFlow<WearSensorSample>(extraBufferCapacity = SAMPLE_BUFFER)
    private val fixes = MutableSharedFlow<LocationFix>(extraBufferCapacity = SAMPLE_BUFFER)
    private val speedUpdates = MutableSharedFlow<Pair<Long, Double>>(extraBufferCapacity = SAMPLE_BUFFER)
    private val gps = MutableStateFlow(WearGpsState.SEARCHING)

    // 마지막 위치의 정확도가 기준 안이었는지. 정확도를 모르면 null이다. 준비 때마다 지운다.
    @Volatile
    private var lastFixAccurate: Boolean? = null

    /** 위치가 잡히는 동안 참이면 시작할 수 있다. 정확도 기준은 [TrackingRuleConfig.maxAccuracyMeters]와 같다. */
    val gpsState: StateFlow<WearGpsState> = gps.asStateFlow()

    private val callback =
        object : ExerciseUpdateCallback {
            override fun onExerciseUpdateReceived(update: ExerciseUpdate) {
                toSamples(update).forEach { updates.tryEmit(it) }
                toSpeeds(update).forEach { speedUpdates.tryEmit(it) }
                toFixes(update).forEach { fix ->
                    // 정확도를 아는 위치만 판정에 쓴다. 기준 밖이면 잡힌 것으로 보지 않는다(013 FR-022, 005와 같은 기준).
                    if (fix.accuracyMeters != UNKNOWN_ACCURACY_METERS) {
                        val accurate = fix.accuracyMeters <= TrackingRuleConfig.DEFAULT.maxAccuracyMeters
                        lastFixAccurate = accurate
                        gps.value = if (accurate) WearGpsState.READY else WearGpsState.SEARCHING
                    }
                    fixes.tryEmit(fix)
                }
            }

            override fun onLapSummaryReceived(lapSummary: ExerciseLapSummary) = Unit

            override fun onRegistered() = Unit

            // 콜백 등록이 실패하면 GPS 상태가 오지 않는다. 찾는 중으로 멈춰 있지 않게 쓸 수 없음으로 바꾼다.
            override fun onRegistrationFailed(throwable: Throwable) {
                Log.w(TAG, "운동 콜백 등록 실패: ${throwable.javaClass.simpleName}: ${throwable.message}")
                gps.value = WearGpsState.UNAVAILABLE
            }

            override fun onAvailabilityChanged(
                dataType: DataType<*, *>,
                availability: Availability,
            ) {
                if (dataType != DataType.LOCATION || availability !is LocationAvailability) return
                Log.i(TAG, "watch_location_availability availability=$availability")
                gps.value =
                    when (availability) {
                        // 준비 단계에는 위치 값이 오지 않아 정확도를 모른다. 받은 위치가 기준 밖이었으면 아직 잡힌 것으로 보지 않는다.
                        LocationAvailability.ACQUIRED_TETHERED, LocationAvailability.ACQUIRED_UNTETHERED -> {
                            if (lastFixAccurate == false) WearGpsState.SEARCHING else WearGpsState.READY
                        }

                        LocationAvailability.UNAVAILABLE, LocationAvailability.NO_GNSS -> {
                            WearGpsState.UNAVAILABLE
                        }

                        else -> {
                            WearGpsState.SEARCHING
                        }
                    }
            }
        }

    /**
     * 측정 중 샘플. 콜백은 [start]가 세션보다 먼저 등록하므로 첫 업데이트를 놓치지 않는다.
     * 구독자가 잠깐 늦어도 [SAMPLE_BUFFER]개까지는 버퍼에 남는다. 구독은 [start]보다 먼저 해야 한다.
     */
    fun samples(): Flow<WearSensorSample> = updates.asSharedFlow()

    /** WATCH 단독 측정의 위치. 시각은 워치 단조 시각이고 속도는 SPEED 값이 있을 때만 실린다. */
    fun locations(): Flow<LocationFix> = fixes.asSharedFlow()

    /** WATCH 단독 측정의 Doppler 속도(단조 시각 ns, m/s). 멈춤·재개 판정에 쓴다. */
    fun speeds(): Flow<Pair<Long, Double>> = speedUpdates.asSharedFlow()

    /**
     * 시작 전에 GPS를 미리 잡는다(US6-1). 실패하면 [gpsState]를 UNAVAILABLE로 바꾸고 예외를 그대로 던진다.
     * 휴대폰+워치 측정이 같은 콜백을 가져갔다가 끝내면 준비 상태도 사라지므로 다시 불러야 한다.
     */
    suspend fun prepare() {
        gps.value = WearGpsState.SEARCHING
        lastFixAccurate = null
        try {
            client.setUpdateCallback(callback)
            client.prepareExerciseAsync(WarmUpConfig(ExerciseType.RUNNING, setOf(DataType.LOCATION))).await()
        } catch (e: Exception) {
            gps.value = WearGpsState.UNAVAILABLE
            throw e
        }
    }

    /** WATCH 단독 측정 시작. GPS와 속도를 함께 받는다. */
    suspend fun startStandalone() {
        client.setUpdateCallback(callback)
        try {
            client.startExercise(exerciseConfig(standalone = true) { client.getCapabilitiesAsync().await() })
        } catch (e: Exception) {
            clearCallback()
            throw e
        }
    }

    override suspend fun start() {
        client.setUpdateCallback(callback)
        try {
            client.startExercise(exerciseConfig(standalone = false) { client.getCapabilitiesAsync().await() })
        } catch (e: Exception) {
            // 시작하지 못하면 콜백을 남겨 두지 않는다. 실패는 router가 REJECTED로 phone에 알린다.
            clearCallback()
            throw e
        }
    }

    override suspend fun pause() {
        client.pauseExercise()
    }

    override suspend fun resume() {
        client.resumeExercise()
    }

    override suspend fun end() {
        try {
            client.endExercise()
        } finally {
            clearCallback()
        }
    }

    // 콜백 해제가 끝날 때까지 기다린다. 늦게 끝난 해제가 바로 뒤의 GPS 준비가 단 같은 콜백을 지우지 않게 한다.
    private suspend fun clearCallback() {
        try {
            withContext(NonCancellable) {
                withTimeoutOrNull(CLEAR_WAIT_MS) { client.clearUpdateCallbackAsync(callback).await() }
            }
        } catch (e: Exception) {
            Log.w(TAG, "운동 콜백 해제 실패: ${e.javaClass.simpleName}")
        }
    }

    private companion object {
        const val TAG = "WearExerciseSensor"
        const val SAMPLE_BUFFER = 256
        const val CLEAR_WAIT_MS = 2_000L

        // Health Services LocationData.ALTITUDE_UNAVAILABLE과 같은 값. companion이 internal이라 직접 쓴다.
        const val ALTITUDE_UNAVAILABLE = Double.MAX_VALUE
        const val UNKNOWN_ACCURACY_METERS = 1_000.0

        suspend fun <T> ListenableFuture<T>.await(): T =
            suspendCancellableCoroutine { continuation ->
                addListener(
                    {
                        try {
                            continuation.resume(get())
                        } catch (e: Exception) {
                            continuation.resumeWithException(e.cause ?: e)
                        }
                    },
                    Runnable::run,
                )
                continuation.invokeOnCancellation { cancel(true) }
            }

        // 정확도를 모르는 위치는 거리에 쓰지 않도록 필터 기준보다 크게 둔다. 경로 점으로는 남는다.
        fun toFixes(update: ExerciseUpdate): List<LocationFix> =
            update.latestMetrics.getData(DataType.LOCATION).map { point ->
                val location = point.value
                val accuracy = (point.accuracy as? LocationAccuracy)?.horizontalPositionErrorMeters ?: UNKNOWN_ACCURACY_METERS
                LocationFix(
                    elapsedRealtimeNanos = point.nanos(),
                    latitude = location.latitude,
                    longitude = location.longitude,
                    altitudeMeters = location.altitude.takeIf { it != ALTITUDE_UNAVAILABLE },
                    accuracyMeters = accuracy,
                    speedMps = null,
                )
            }

        /** Doppler 속도. 위치와 다른 시각으로 오므로 따로 낸다. */
        fun toSpeeds(update: ExerciseUpdate): List<Pair<Long, Double>> =
            update.latestMetrics.getData(DataType.SPEED).map { it.nanos() to it.value.toDouble() }

        val UNTRUSTED_STATUS =
            setOf(HeartRateAccuracy.SensorStatus.UNRELIABLE, HeartRateAccuracy.SensorStatus.NO_CONTACT)

        fun toSamples(update: ExerciseUpdate): List<WearSensorSample> {
            val heartRates =
                update.latestMetrics.getData(DataType.HEART_RATE_BPM).map { point ->
                    val bpm = point.value.roundToInt()
                    val sensorTrusted = (point.accuracy as? HeartRateAccuracy)?.sensorStatus !in UNTRUSTED_STATUS
                    WearSensorSample(point.nanos(), bpm.takeIf { it > 0 }, null, HeartRatePolicy.isTrusted(bpm, sensorTrusted))
                }
            val cadences =
                update.latestMetrics.getData(DataType.STEPS_PER_MINUTE).map { point ->
                    WearSensorSample(point.nanos(), null, point.value.toDouble(), trusted = true)
                }
            return (heartRates + cadences).sortedBy { it.elapsedRealtimeNanos }
        }

        fun SampleDataPoint<*>.nanos(): Long = timeDurationFromBoot.toNanos()
    }
}
