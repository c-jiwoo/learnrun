package com.learnrun.wear.sensor

import android.content.Context
import android.location.LocationManager
import androidx.health.services.client.ExerciseClient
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
import com.learnrun.wear.connection.WearStartException
import com.learnrun.wear.connection.WearStartFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    SEARCHING_SLOW,
    READY,
    UNAVAILABLE,
    FAILED,
    LOCATION_OFF,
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
class WearExerciseSensor internal constructor(
    private val client: ExerciseClient,
    private val locationEnabled: () -> Boolean = { true },
) : WearMeasurement {
    constructor(context: Context) : this(
        HealthServices.getClient(context.applicationContext).exerciseClient,
        { context.getSystemService(LocationManager::class.java).isLocationEnabled },
    )

    private val updates = MutableSharedFlow<WearSensorSample>(extraBufferCapacity = SAMPLE_BUFFER)
    private val fixes = MutableSharedFlow<LocationFix>(extraBufferCapacity = SAMPLE_BUFFER)
    private val speedUpdates = MutableSharedFlow<Pair<Long, Double>>(extraBufferCapacity = SAMPLE_BUFFER)
    private val gps = MutableStateFlow(WearGpsState.SEARCHING)

    /** 위치가 잡히는 동안 참이면 시작할 수 있다. 정확도 기준은 [TrackingRuleConfig.maxAccuracyMeters]와 같다. */
    val gpsState: StateFlow<WearGpsState> = gps.asStateFlow()

    // WATCH 준비와 PHONE_WATCH 시작도 같은 센서를 쓰므로 비동기 해제 완료까지 직렬화한다.
    private val sessionMutex = Mutex()

    @Volatile private var callback: ExerciseUpdateCallback? = null

    @Volatile private var preparingGps = false

    @Volatile private var preparationFailed = false

    @Volatile private var lastFixAccurate: Boolean? = null

    @Volatile private var receivedLocation = false

    private fun createCallback(registration: CompletableDeferred<Unit>? = null) =
        object : ExerciseUpdateCallback {
            override fun onExerciseUpdateReceived(update: ExerciseUpdate) {
                if (callback !== this) return
                if (preparingGps && update.exerciseStateInfo.state.isEnded) {
                    preparationFailed = true
                    gps.value = WearGpsState.FAILED
                    logger.warning("watch_gps phase=prepare_ended reason=${update.exerciseStateInfo.endReason}")
                    return
                }
                toSamples(update).forEach { updates.tryEmit(it) }
                toSpeeds(update).forEach { speedUpdates.tryEmit(it) }
                toFixes(update).forEach { fix ->
                    if (!receivedLocation) {
                        logger.info("watch_gps phase=first_location accuracy=${fix.accuracyMeters}")
                        receivedLocation = true
                    }
                    if (!preparationFailed && fix.accuracyMeters != UNKNOWN_ACCURACY_METERS) {
                        val accurate = fix.accuracyMeters <= TrackingRuleConfig.DEFAULT.maxAccuracyMeters
                        lastFixAccurate = accurate
                        gps.value = if (accurate) WearGpsState.READY else WearGpsState.SEARCHING
                    }
                    fixes.tryEmit(fix)
                }
            }

            override fun onLapSummaryReceived(lapSummary: ExerciseLapSummary) = Unit

            override fun onRegistered() {
                if (callback !== this) return
                registration?.complete(Unit)
            }

            override fun onRegistrationFailed(throwable: Throwable) {
                if (callback !== this) return
                if (preparingGps) {
                    preparationFailed = true
                    gps.value = WearGpsState.FAILED
                }
                registration?.completeExceptionally(throwable)
                java.util.logging.Logger
                    .getLogger(WearExerciseSensor::class.java.name)
                    .warning("운동 콜백 등록 실패: ${throwable.javaClass.simpleName}")
            }

            override fun onAvailabilityChanged(
                dataType: DataType<*, *>,
                availability: Availability,
            ) {
                if (dataType != DataType.LOCATION || availability !is LocationAvailability) return
                if (callback !== this || preparationFailed) return
                logger.info("watch_gps phase=availability value=$availability")
                if (!locationEnabled()) {
                    gps.value = WearGpsState.LOCATION_OFF
                    return
                }
                gps.value =
                    when (availability) {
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

    /** 서비스 승격 뒤 호출한다. 등록·준비 요청 실패와 단순 GPS 탐색을 구분한다. */
    suspend fun prepare() =
        sessionMutex.withLock {
            gps.value = WearGpsState.SEARCHING
            preparingGps = true
            preparationFailed = false
            lastFixAccurate = null
            receivedLocation = false
            try {
                check(locationEnabled()) { "워치 위치 기능이 꺼져 있다" }
                registerForStart()
                logger.info("watch_gps phase=callback_registered")
                val accepted =
                    withTimeoutOrNull(PREPARE_REQUEST_TIMEOUT_MS) {
                        client.prepareExerciseAsync(WarmUpConfig(ExerciseType.RUNNING, setOf(DataType.LOCATION))).await()
                        true
                    }
                check(accepted == true) { "GPS 준비 요청 확인 시간 초과" }
                logger.info("watch_gps phase=prepare_accepted")
                Unit
            } catch (cancelled: CancellationException) {
                clearAfterFailure(cancelled)
                throw cancelled
            } catch (error: Exception) {
                preparationFailed = true
                gps.value = if (locationEnabled()) WearGpsState.FAILED else WearGpsState.LOCATION_OFF
                clearAfterFailure(error)
                throw error
            }
        }

    /** WATCH 단독 측정 시작. GPS와 속도를 함께 받는다. */
    suspend fun startStandalone() =
        sessionMutex.withLock {
            preparingGps = false
            preparationFailed = false
            try {
                registerForStart()
                client.startExercise(exerciseConfig(standalone = true) { client.getCapabilitiesAsync().await() })
            } catch (error: Exception) {
                clearAfterFailure(error)
                throw error
            }
        }

    override suspend fun start() =
        sessionMutex.withLock {
            preparingGps = false
            preparationFailed = false
            try {
                registerForStart()
                client.startExercise(exerciseConfig(standalone = false) { client.getCapabilitiesAsync().await() })
            } catch (error: Exception) {
                // 취소돼도 등록한 콜백의 해제 완료 전에는 다음 시작으로 넘어가지 않는다.
                clearAfterFailure(error)
                throw error
            }
        }

    private suspend fun registerForStart() {
        val pending = CompletableDeferred<Unit>()
        // 각 요청의 콜백이 자기 응답만 완료하게 해 이전 요청의 늦은 응답을 재시도 성공으로 오판하지 않는다.
        try {
            registerCallback(pending)
            // 콜백 등록 확인용 잠정 상한이다. 센서·심박 측정 대기 시간이 아니다.
            if (withTimeoutOrNull(REGISTRATION_TIMEOUT_MS) {
                    pending.await()
                    true
                } != true
            ) {
                throw IllegalStateException("운동 콜백 등록 확인 시간 초과")
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            throw WearStartException(
                if (error is SecurityException) WearStartFailure.PERMISSION else WearStartFailure.CALLBACK_REGISTRATION,
                error,
            )
        } finally {
            pending.cancel()
        }
    }

    private suspend fun registerCallback(pending: CompletableDeferred<Unit>? = null) {
        clearCallback()
        val registered = createCallback(pending)
        callback = registered
        client.setUpdateCallback(registered)
    }

    private suspend fun clearCallback() {
        val registered = callback ?: return
        withContext(NonCancellable) {
            // 해제가 멈춰도 시작·종료 호출을 무기한 점유하지 않는 잠정 상한이다.
            val cleared =
                withTimeoutOrNull(REGISTRATION_TIMEOUT_MS) {
                    client.clearUpdateCallbackAsync(registered).await()
                    true
                }
            check(cleared == true) { "운동 콜백 해제 확인 시간 초과" }
            callback = null
        }
    }

    private suspend fun clearAfterFailure(error: Exception) {
        try {
            clearCallback()
        } catch (cleanupError: Exception) {
            error.addSuppressed(cleanupError)
            java.util.logging.Logger
                .getLogger(WearExerciseSensor::class.java.name)
                .warning("운동 콜백 해제 실패: ${cleanupError.javaClass.simpleName}")
        }
    }

    override suspend fun pause() {
        sessionMutex.withLock { client.pauseExercise() }
    }

    override suspend fun resume() {
        sessionMutex.withLock { client.resumeExercise() }
    }

    override suspend fun end() {
        sessionMutex.withLock {
            preparingGps = false
            try {
                client.endExercise()
            } finally {
                clearCallback()
            }
        }
    }

    private companion object {
        val logger: java.util.logging.Logger =
            java.util.logging.Logger
                .getLogger(WearExerciseSensor::class.java.name)

        // 기존 359에서 사용한 준비 API 응답 상한. GPS fix 대기 시간이 아니며 실기기 검증 후 조정한다.
        const val PREPARE_REQUEST_TIMEOUT_MS = 15_000L
        const val REGISTRATION_TIMEOUT_MS = 3_000L
        const val SAMPLE_BUFFER = 256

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
