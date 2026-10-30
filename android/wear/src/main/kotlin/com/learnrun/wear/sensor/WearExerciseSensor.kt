package com.learnrun.wear.sensor

import android.annotation.SuppressLint
import android.content.Context
import androidx.health.services.client.ExerciseClient
import androidx.health.services.client.ExerciseUpdateCallback
import androidx.health.services.client.HealthServices
import androidx.health.services.client.data.Availability
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.ExerciseLapSummary
import androidx.health.services.client.data.ExerciseState
import androidx.health.services.client.data.ExerciseTrackedStatus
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
import com.learnrun.wear.connection.WearSampleSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.logging.Logger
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

/** 운동이 완전히 끝났다는 신호. 끝나는 중(ENDING)은 마지막 묶음이 아직 오기 전이라 넣지 않는다. */
internal fun isEndSignal(state: ExerciseState): Boolean = state.isEnded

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
 * - 시작이 실패하면 남아 있는 우리 운동 세션을 끝내고 한 번만 다시 시도한다. phone의 10초 확인 안에 끝나도록 기다림을 짧게 둔다.
 * - 끝낼 때는 밀린 값을 내보내고([ExerciseClient.flushAsync]) 운동을 끝낸 뒤, 끝남(ENDED) 업데이트가 올 때까지 콜백을 남겨
 *   마지막 묶음까지 받는다. 그 뒤 [samples]를 끝내 송신이 남은 값을 다 보내고 멈출 수 있게 한다.
 */
class WearExerciseSensor internal constructor(
    private val client: ExerciseClient,
    // 운동 시작 호출. 테스트는 ExerciseConfig(JVM 스텁에 없는 Bundle을 씀)를 만들지 않도록 대역을 넘긴다.
    private val startOverride: (suspend (standalone: Boolean) -> Unit)? = null,
) : WearSampleSource {
    constructor(context: Context) : this(HealthServices.getClient(context.applicationContext).exerciseClient)

    // 샘플 사이에 세션 끝 표시를 같은 순서로 넣는다. 끝 표시 뒤 샘플 Flow가 끝난다.
    private val updates = MutableSharedFlow<SensorEvent>(extraBufferCapacity = EVENT_BUFFER)

    @Volatile
    private var endedSignal: CompletableDeferred<Unit>? = null

    // 우리가 시작한 운동(휴대폰+워치 또는 워치만)이 진행 중이다. 그동안은 시작 실패를 고치려고 운동을 끝내지 않는다.
    @Volatile
    private var sessionActive = false

    // 워치만 달리기를 시작하는 중이거나 기록 중이다. 시작을 부른 순간부터 참이라 시작이 끝나기 전에 온 휴대폰+워치 시작도 막는다.
    @Volatile
    private var standaloneSession = false

    /** 워치만 달리기를 시작하는 중이거나 기록 중이면 true다. 휴대폰+워치 시작을 거절할 때 본다. */
    val standaloneActive: Boolean get() = standaloneSession

    // 운동을 시작할 때마다 늘린다. 샘플에 붙여 앞 운동의 구독자가 다음 운동 샘플을 받지 않게 한다.
    @Volatile
    private var session = 0L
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
                emitSamples(toSamples(update))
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
                if (isEndSignal(update.exerciseStateInfo.state)) onEnded()
            }

            override fun onLapSummaryReceived(lapSummary: ExerciseLapSummary) = Unit

            override fun onRegistered() = Unit

            // 콜백 등록이 실패하면 GPS 상태가 오지 않는다. 찾는 중으로 멈춰 있지 않게 쓸 수 없음으로 바꾼다.
            override fun onRegistrationFailed(throwable: Throwable) {
                logger.warning("운동 콜백 등록 실패: ${throwable.javaClass.name}: ${throwable.message}")
                gps.value = WearGpsState.UNAVAILABLE
            }

            override fun onAvailabilityChanged(
                dataType: DataType<*, *>,
                availability: Availability,
            ) {
                if (dataType != DataType.LOCATION || availability !is LocationAvailability) return
                logger.info("watch_location_availability availability=$availability")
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

    // 콜백이 받은 샘플을 낸다. JVM 테스트는 Health Services 값 객체를 만들 수 없어 이 함수로 바로 넣는다.
    internal fun emitSamples(samples: List<WearSensorSample>) {
        val current = session
        samples.forEach { sample ->
            if (!updates.tryEmit(SensorEvent.Sample(sample, current))) logger.warning("센서 샘플 버퍼가 가득 차 버림")
        }
    }

    // 끝 표시가 버퍼가 가득 차 빠지면 앞 구독자는 다음 운동의 첫 샘플을 보고 끝난다(samples).
    private fun emitEnd() {
        if (!updates.tryEmit(SensorEvent.SessionEnded)) logger.warning("센서 버퍼가 가득 차 세션 끝 표시를 넣지 못함")
    }

    // 끝남 업데이트는 마지막 묶음을 함께 싣는다. 샘플을 낸 뒤에 알려야 끝낸 쪽이 콜백을 너무 일찍 떼지 않는다.
    internal fun onEnded() {
        endedSignal?.complete(Unit)
    }

    /**
     * 측정 중 샘플. 콜백은 [start]가 세션보다 먼저 등록하므로 첫 업데이트를 놓치지 않는다.
     * 구독자가 잠깐 늦어도 [EVENT_BUFFER]개까지는 버퍼에 남는다. 구독은 [start]보다 먼저 해야 한다.
     * [end]가 세션을 끝내면 그때까지 받은 샘플을 다 낸 뒤 Flow가 끝난다.
     * 처음 받은 샘플의 운동만 낸다. 끝 표시를 놓쳐도 다른 운동의 샘플이 오면 그 앞에서 끝난다.
     */
    override fun samples(): Flow<WearSensorSample> =
        flow {
            var owner: Long? = null
            emitAll(
                updates.transformWhile { event ->
                    when (event) {
                        SensorEvent.SessionEnded -> {
                            false
                        }

                        is SensorEvent.Sample -> {
                            val mine = owner ?: event.session.also { owner = it }
                            if (event.session != mine) {
                                logger.warning("끝 표시 없이 다음 운동 샘플이 와 앞 운동 샘플 구독을 끝냄")
                                false
                            } else {
                                emit(event.value)
                                true
                            }
                        }
                    }
                },
            )
        }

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

    /** WATCH 단독 측정 시작. GPS와 속도를 함께 받는다. 시작을 부른 순간부터 [standaloneActive]가 참이다. */
    suspend fun startStandalone() {
        standaloneSession = true
        try {
            startWithRetry(standalone = true)
        } catch (e: Exception) {
            standaloneSession = false
            throw e
        }
    }

    /**
     * 휴대폰+워치 측정 시작. 실패하면 한 번 다시 시도하고 그래도 실패하면 예외를 던진다. router가 REJECTED로 phone에 알린다.
     * 워치만 달리기를 시작하는 중이거나 기록 중이면 같은 운동 세션을 덮어쓰므로 시작하지 않고 바로 실패한다.
     */
    override suspend fun start() {
        check(!standaloneSession) { "워치만 달리기 운동이 진행 중이라 휴대폰+워치 측정을 시작하지 않는다" }
        startWithRetry(standalone = false)
    }

    private suspend fun startWithRetry(standalone: Boolean) {
        try {
            startSession(standalone)
        } catch (e: CancellationException) {
            throw e
        } catch (first: Exception) {
            // 다른 우리 운동이 이미 돌거나 시작하는 중이면(예: 워치만 달리기) 끝내지 않는다. 사용자의 기록을 지키려고 다시 시도하지 않는다.
            if (sessionActive || (!standalone && standaloneSession)) {
                logger.warning("운동 시작 실패, 진행 중인 우리 운동이 있어 다시 시도하지 않음 standalone=$standalone: ${first.javaClass.name}")
                throw first
            }
            logger.warning("운동 시작 실패, 한 번 다시 시도 standalone=$standalone: ${first.javaClass.name}: ${first.message}")
            endLingeringExercise()
            startSession(standalone)
        }
    }

    private suspend fun startSession(standalone: Boolean) {
        session++
        client.setUpdateCallback(callback)
        try {
            startOverride?.invoke(standalone)
                ?: client.startExercise(exerciseConfig(standalone) { client.getCapabilitiesAsync().await() })
        } catch (e: Exception) {
            // 시작하지 못하면 콜백을 남겨 두지 않는다.
            clearCallback()
            throw e
        }
        sessionActive = true
    }

    // 프로세스가 죽기 전에 시작한 우리 운동이 남아 있으면 새 운동을 시작하지 못할 수 있다. 끝남을 짧게 기다린 뒤 다시 시작한다.
    // ExerciseTrackedStatus 상수는 공개 API인데 Kotlin companion으로 읽으면 lint가 RestrictedApi로 잘못 잡는다.
    @SuppressLint("RestrictedApi")
    private suspend fun endLingeringExercise() {
        val status =
            try {
                client.getCurrentExerciseInfoAsync().await().exerciseTrackedStatus
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warning("현재 운동 조회 실패: ${e.javaClass.name}")
                return
            }
        logger.info("현재 운동 상태 trackedStatus=$status")
        if (status != ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS) return
        // 남은 운동의 마지막 값이 새 측정 샘플로 나가지 않게 끝남만 보는 콜백을 따로 단다.
        val ended = CompletableDeferred<Unit>()
        val ending =
            object : ExerciseUpdateCallback {
                override fun onExerciseUpdateReceived(update: ExerciseUpdate) {
                    if (isEndSignal(update.exerciseStateInfo.state)) ended.complete(Unit)
                }

                override fun onLapSummaryReceived(lapSummary: ExerciseLapSummary) = Unit

                override fun onRegistered() = Unit

                override fun onRegistrationFailed(throwable: Throwable) = Unit

                override fun onAvailabilityChanged(
                    dataType: DataType<*, *>,
                    availability: Availability,
                ) = Unit
            }
        client.setUpdateCallback(ending)
        try {
            client.endExercise()
            withTimeoutOrNull(LINGERING_END_WAIT_MS) { ended.await() } ?: logger.warning("남은 운동 끝남을 받지 못함")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warning("남은 운동 종료 실패: ${e.javaClass.name}: ${e.message}")
        } finally {
            clearCallback(ending)
        }
    }

    override suspend fun pause() {
        client.pauseExercise()
    }

    override suspend fun resume() {
        client.resumeExercise()
    }

    /** 휴대폰+워치 측정 종료. 밀린 값과 끝남 업데이트의 마지막 묶음까지 [samples]로 낸 뒤 Flow를 끝낸다. */
    override suspend fun end() {
        try {
            try {
                val flushed =
                    withTimeoutOrNull(FLUSH_WAIT_MS) {
                        client.flushAsync().await()
                        true
                    }
                if (flushed == null) logger.warning("운동 값 내보내기 시간 초과")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warning("운동 값 내보내기 실패: ${e.javaClass.name}: ${e.message}")
            }
            val ended = CompletableDeferred<Unit>()
            endedSignal = ended
            client.endExercise()
            if (withTimeoutOrNull(ENDED_WAIT_MS) { ended.await() } == null) logger.warning("운동 끝남 업데이트를 받지 못함")
        } finally {
            endedSignal = null
            sessionActive = false
            emitEnd()
            clearCallback()
        }
    }

    /** 워치만 달리기 종료. 기록은 이미 확정했으므로 끝남 업데이트를 기다리지 않고 바로 콜백을 뗀다. */
    suspend fun endStandalone() {
        try {
            client.endExercise()
        } finally {
            sessionActive = false
            standaloneSession = false
            emitEnd()
            clearCallback()
        }
    }

    // 콜백 해제가 끝날 때까지 기다린다. 늦게 끝난 해제가 바로 뒤의 GPS 준비가 단 같은 콜백을 지우지 않게 한다.
    private suspend fun clearCallback(target: ExerciseUpdateCallback = callback) {
        try {
            withContext(NonCancellable) {
                withTimeoutOrNull(CLEAR_WAIT_MS) { client.clearUpdateCallbackAsync(target).await() }
            }
        } catch (e: Exception) {
            logger.warning("운동 콜백 해제 실패: ${e.javaClass.simpleName}")
        }
    }

    private sealed interface SensorEvent {
        data class Sample(
            val value: WearSensorSample,
            val session: Long,
        ) : SensorEvent

        data object SessionEnded : SensorEvent
    }

    private companion object {
        val logger: Logger = Logger.getLogger(WearExerciseSensor::class.java.name)

        // 끝날 때 마지막 묶음(1분 넘는 심박·케이던스)이 한꺼번에 와도 버리지 않게 넉넉히 둔다.
        const val EVENT_BUFFER = 4_096
        const val SAMPLE_BUFFER = 256

        // 종료는 메시지 큐 안에서 돌므로 내보내기·끝남 대기·콜백 해제를 합쳐 5초 안에 끝낸다(테스트로 고정).
        // 끝남을 못 받으면 마지막 묶음 일부를 잃을 수 있다.
        const val FLUSH_WAIT_MS = 1_500L
        const val ENDED_WAIT_MS = 2_500L
        const val CLEAR_WAIT_MS = 1_000L

        // phone은 시작 확인을 10초 기다린다. 다시 시작할 시간을 남긴다.
        const val LINGERING_END_WAIT_MS = 3_000L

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
