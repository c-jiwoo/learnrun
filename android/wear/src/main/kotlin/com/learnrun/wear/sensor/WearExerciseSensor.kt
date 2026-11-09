package com.learnrun.wear.sensor

import android.annotation.SuppressLint
import android.content.Context
import android.location.LocationManager
import android.os.SystemClock
import android.util.Log
import androidx.health.services.client.ExerciseClient
import androidx.health.services.client.ExerciseUpdateCallback
import androidx.health.services.client.HealthServices
import androidx.health.services.client.data.Availability
import androidx.health.services.client.data.BatchingMode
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
import com.learnrun.core.data.watch.WatchLatencyTrace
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
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.transformWhile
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
 * Health Services 운동 세션과 직접 심박 센서를 조율한다(013 T015, research 6절).
 *
 * - PHONE_WATCH에서는 위치를 phone이 재므로 GPS를 켜지 않는다. 일시정지도 phone 명령을 따른다.
 * - WATCH 단독(US6)은 [prepare]로 GPS를 먼저 잡고 [startStandalone]으로 위치·속도까지 받는다. 위치는 [locations]로 낸다.
 * - 심박과 케이던스는 서로 다른 시각에 들어오므로 데이터 포인트마다 샘플 하나를 낸다. 없는 값은 null이다.
 * - 0 이하 심박은 측정 실패로 비운다. 양수 중 센서 신뢰 불가·접촉 없음이거나 30~230bpm 밖이면 trusted=false로 남긴다(FR-013).
 * - 시작·일시정지·재개·종료는 phone 명령을 받은 router가 부른다.
 */
class WearExerciseSensor internal constructor(
    private val client: ExerciseClient,
    // 운동 시작 호출. JVM 테스트는 ExerciseConfig(스텁에 없는 Bundle을 씀)를 만들 수 없어 대역을 넘긴다.
    private val startOverride: (suspend (standalone: Boolean) -> Unit)? = null,
    // 샘플과 같은 부팅 기준 단조 시각(ns). 시작 전에 찍힌 샘플을 거를 때 쓴다.
    private val nowNanos: () -> Long = { Long.MIN_VALUE },
    private val trace: WatchLatencyTrace = WatchLatencyTrace.None,
    private val diagnosticLog: (String) -> Unit = {},
    private val realtimeSensors: RealtimeSensorSource? = null,
    // 마지막 인자라 테스트가 뒤 람다로 넘긴다.
    private val locationEnabled: () -> Boolean = { true },
) : WearMeasurement {
    constructor(context: Context, trace: WatchLatencyTrace = WatchLatencyTrace.None) : this(
        HealthServices.getClient(context.applicationContext).exerciseClient,
        locationEnabled = { context.getSystemService(LocationManager::class.java).isLocationEnabled },
        nowNanos = SystemClock::elapsedRealtimeNanos,
        realtimeSensors = RealtimeWearSensors(context.applicationContext),
        diagnosticLog = { message ->
            if (Log.isLoggable(CADENCE_TRACE_TAG, Log.DEBUG)) Log.d(CADENCE_TRACE_TAG, message)
        },
        trace = trace,
    )

    /**
     * 시작이 실패했을 때 남은 우리 운동을 끝내도 되는지. 런타임이 워치만 복구 질문이 남아 있으면 false를 돌려준다.
     * 진행 중인지(sessionActive)는 메모리에만 있어 프로세스가 다시 뜬 뒤의 워치만 기록을 알 수 없기 때문이다.
     */
    @Volatile var canEndLingeringExercise: suspend () -> Boolean = { true }

    // 샘플 사이에 운동 확인·끝 표시를 같은 순서로 넣는다. 구독자는 시작이 확인된 운동에만 묶이고 끝 표시에서 끝난다.
    private val updates = MutableSharedFlow<SensorEvent>(extraBufferCapacity = EVENT_BUFFER)

    // 시작을 시도할 때마다 늘린다. 시작이 확인된 번호의 샘플만 구독자에게 간다.
    // 콜백 등록 중이나 실패한 시도에 들어온 값(이전 프로세스가 남긴 운동 등)은 확인되지 않은 번호라 버려진다.
    @Volatile private var session = 0L

    // 우리가 시작한 운동(휴대폰+워치 또는 워치만)이 진행 중이다. 그동안은 시작 실패를 고치려고 운동을 끝내지 않는다.
    @Volatile private var sessionActive = false

    private val sampleSelector = WearSensorSampleSelector()

    @Volatile private var endedSignal: CompletableDeferred<Unit>? = null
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
                val samples = toSamples(update)
                val cadenceTimes = samples.filter { it.cadenceSpm != null }.map { it.elapsedRealtimeNanos }
                diagnosticLog(
                    "stage=health_update session=$session cadenceCount=${cadenceTimes.size} firstSampleMs=${cadenceTimes.firstOrNull()?.div(
                        1_000_000,
                    )} lastSampleMs=${cadenceTimes.lastOrNull()?.div(1_000_000)} nowMs=${nowNanos() / 1_000_000}",
                )
                emitHealthSamples(samples)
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
                // 끝남 업데이트는 마지막 묶음을 함께 싣는다. 샘플을 낸 뒤에 알려야 끝낸 쪽이 콜백을 너무 일찍 떼지 않는다.
                if (isEndSignal(update.exerciseStateInfo.state)) onEnded()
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

    // 콜백이 받은 샘플을 낸다. JVM 테스트는 Health Services 값 객체를 만들 수 없어 이 함수로 바로 넣는다.
    internal fun emitSamples(samples: List<WearSensorSample>) {
        val current = session
        samples.forEach { sample ->
            if (!updates.tryEmit(SensorEvent.Sample(sample, current))) logger.warning("센서 샘플 버퍼가 가득 차 버림")
        }
    }

    internal fun emitHealthSamples(samples: List<WearSensorSample>) {
        emitSamples(samples.flatMap { sampleSelector.select(it, direct = false, nowNanos = nowNanos()) })
    }

    internal fun onEnded() {
        endedSignal?.complete(Unit)
    }

    // 끝 표시가 버퍼가 가득 차 빠지면 앞 구독자는 다음 운동의 첫 샘플을 보고 끝난다([samples]).
    private fun emitEnd() {
        if (!updates.tryEmit(SensorEvent.SessionEnded)) logger.warning("센서 버퍼가 가득 차 운동 끝 표시를 넣지 못함")
    }

    /**
     * 측정 중 샘플. 콜백은 [start]가 세션보다 먼저 등록하므로 첫 업데이트를 놓치지 않는다.
     * 구독자가 잠깐 늦어도 [EVENT_BUFFER]개까지는 버퍼에 남는다. 구독은 [start]보다 먼저 해야 한다.
     *
     * - 구독자는 구독 뒤 처음으로 시작이 확인된 운동에 묶인다. 확인 전에 온 샘플은 잠시 모았다가 그 운동 것만 낸다.
     *   콜백 등록 중이나 실패한 시도에 들어온 값(이전 프로세스가 남긴 운동, 해제가 늦은 콜백의 끝남 묶음)은 버린다.
     * - 시작을 요청한 시각보다 먼저 찍힌 샘플은 내지 않는다.
     * - [end]가 운동을 끝내면 그때까지 받은 샘플을 다 낸 뒤 끝난다. 끝 표시를 놓쳐도 다음에 시작이 확인된 운동이
     *   나타나면 그 앞에서 끝난다. 끝난 run의 송신이 다음 run 샘플을 앞 run 번호로 보내지 않게 하려는 것이다.
     */
    fun samples(): Flow<WearSensorSample> =
        flow {
            var owner: Long? = null
            var since = Long.MIN_VALUE
            val early = ArrayDeque<SensorEvent.Sample>()
            emitAll(
                updates.transformWhile { event ->
                    val bound = owner
                    when (event) {
                        SensorEvent.SessionEnded -> {
                            // 묶이기 전의 끝 표시는 앞 운동 것이다.
                            bound == null
                        }

                        is SensorEvent.Confirmed -> {
                            when {
                                bound == null -> {
                                    owner = event.session
                                    since = event.startNanos
                                    early
                                        .filter { it.session == event.session && it.value.elapsedRealtimeNanos >= since }
                                        .forEach { emit(it.value) }
                                    early.clear()
                                    true
                                }

                                event.session == bound -> {
                                    true
                                }

                                else -> {
                                    logger.warning("끝 표시 없이 다음 운동이 시작돼 앞 운동 샘플 구독을 끝냄")
                                    false
                                }
                            }
                        }

                        is SensorEvent.Sample -> {
                            if (bound == null) {
                                if (early.size >= EVENT_BUFFER) early.removeFirst()
                                early.addLast(event)
                            } else if (event.session == bound && event.value.elapsedRealtimeNanos >= since) {
                                emit(event.value)
                            }
                            true
                        }
                    }
                },
            )
        }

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
    suspend fun startStandalone() = sessionMutex.withLock { startWithRetry(standalone = true) }

    /**
     * PHONE_WATCH 측정 시작. 운동 시작 요청이 실패하면, 이전 프로세스가 남긴 우리 운동(OWNED)이 있고 지금 우리 운동이
     * 없을 때만 그 운동을 끝내고 한 번 다시 시도한다. 다른 앱의 운동이나 진행 중인 우리 운동은 건드리지 않는다.
     */
    override suspend fun start() = start(deadlineNanos = null)

    /** [deadlineNanos](부팅 기준 ns)까지 다시 시도할 시간이 남지 않았으면 남은 운동을 끝내고 다시 시도하지 않는다. */
    suspend fun start(deadlineNanos: Long?) = sessionMutex.withLock { startWithRetry(standalone = false, deadlineNanos) }

    private suspend fun startWithRetry(
        standalone: Boolean,
        deadlineNanos: Long? = null,
    ) {
        try {
            startOnce(standalone)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (first: Exception) {
            // 콜백 등록·권한 실패는 운동이 남아 있어서 생기는 실패가 아니다.
            if (first is WearStartException || sessionActive) throw first
            if (deadlineNanos != null && nowNanos() + RETRY_BUDGET_NANOS > deadlineNanos) {
                logger.warning("휴대폰 확인 시간 안에 다시 시작할 수 없어 다시 시도하지 않음")
                throw first
            }
            // 워치만 복구 질문이 남아 있으면 그 운동이 사용자 기록일 수 있어 끝내지 않는다.
            if (!canEndLingeringExercise() || !endLingeringExercise()) throw first
            logger.warning("남은 우리 운동을 끝내고 한 번 다시 시작 standalone=$standalone: ${first.javaClass.simpleName}")
            startOnce(standalone)
        }
    }

    private suspend fun startOnce(standalone: Boolean) {
        preparingGps = false
        preparationFailed = false
        try {
            registerForStart()
            val attempt = ++session
            val startNanos = nowNanos()
            sampleSelector.reset()
            startRealtime(attempt)
            val overrides = batchingOverrides(standalone) { client.getCapabilitiesAsync().await() }
            startOverride?.invoke(standalone) ?: client.startExercise(exerciseConfig(standalone, overrides))
            // 화면이 꺼진 동안 표본이 늦게 오는지 가르려고 심박 5초 배치를 요청했는지 남긴다(S15P31E104-429).
            trace.batching(standalone, heartRate5s = BatchingMode.HEART_RATE_5_SECONDS in overrides)
            sessionActive = true
            if (!updates.tryEmit(SensorEvent.Confirmed(attempt, startNanos))) logger.warning("센서 버퍼가 가득 차 시작 확인 표시를 넣지 못함")
        } catch (error: Exception) {
            // 취소돼도 등록한 콜백의 해제 완료 전에는 다음 시작으로 넘어가지 않는다.
            clearAfterFailure(error)
            throw error
        }
    }

    /** 이전 프로세스가 남긴 우리 운동이 있으면 끝내고 true를 돌려준다. 조회 실패·다른 앱 운동·운동 없음은 false다. */
    @SuppressLint("RestrictedApi")
    private suspend fun endLingeringExercise(): Boolean {
        val status =
            try {
                client.getCurrentExerciseInfoAsync().await().exerciseTrackedStatus
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                logger.warning("현재 운동 조회 실패: ${error.javaClass.simpleName}")
                return false
            }
        logger.info("현재 운동 상태 trackedStatus=$status")
        // ExerciseTrackedStatus 상수는 공개 API인데 Kotlin companion으로 읽으면 lint가 RestrictedApi로 잘못 잡는다.
        if (status != ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS) return false
        val ended = CompletableDeferred<Unit>()
        // 남은 운동의 마지막 값이 새 측정 샘플로 나가지 않게 끝남만 보는 콜백을 따로 단다.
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
        return try {
            client.setUpdateCallback(ending)
            val completed =
                withTimeoutOrNull(ENDED_WAIT_MS) {
                    client.endExercise()
                    ended.await()
                    true
                }
            if (completed == null) logger.warning("남은 운동 종료 응답이나 끝남을 받지 못함")
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            logger.warning("남은 운동 종료 실패: ${error.javaClass.simpleName}")
            false
        } finally {
            withContext(NonCancellable) {
                try {
                    withTimeoutOrNull(CLEAR_WAIT_MS) { client.clearUpdateCallbackAsync(ending).await() }
                } catch (error: Exception) {
                    logger.warning("남은 운동 콜백 해제 실패: ${error.javaClass.simpleName}")
                }
            }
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
        stopRealtime()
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
        sessionMutex.withLock {
            try {
                client.pauseExercise()
            } finally {
                stopRealtime()
            }
        }
    }

    override suspend fun resume() {
        sessionMutex.withLock {
            try {
                startRealtime(session)
                client.resumeExercise()
            } catch (error: Exception) {
                stopRealtime()
                throw error
            }
        }
    }

    private fun startRealtime(attempt: Long) {
        try {
            realtimeSensors?.start { sample ->
                if (session == attempt) {
                    sampleSelector.select(sample, direct = true, nowNanos = nowNanos()).forEach { selected ->
                        if (!updates.tryEmit(SensorEvent.Sample(selected, attempt))) logger.warning("직접 센서 샘플 버퍼가 가득 차 버림")
                    }
                }
            }
        } catch (error: Exception) {
            stopRealtime()
            if (error is CancellationException) throw error
            // 직접 심박은 보조 경로다. 등록 실패가 Health Services 운동 시작·재개를 막지 않게 한다.
            logger.log(java.util.logging.Level.WARNING, "직접 심박 수집 시작 실패, Health Services 수집 유지", error)
        }
    }

    private fun stopRealtime() {
        try {
            realtimeSensors?.stop()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            logger.log(java.util.logging.Level.WARNING, "직접 심박 수집 정리 실패", error)
        } finally {
            sampleSelector.stopDirect()
        }
    }

    /**
     * PHONE_WATCH 종료. 메시지 큐 안에서 돌므로 5초 안에 끝낸다: 밀린 값 내보내기(≤1.5초) → 운동 종료 →
     * 마지막 묶음을 싣는 끝남(ENDED) 업데이트 대기(≤2.5초) → 콜백 해제(≤1초). 그 뒤 [samples]를 끝내
     * 송신이 남은 값을 다 보내고 멈출 수 있게 한다. 끝남을 못 받으면 마지막 묶음 일부를 잃을 수 있다.
     * 콜백 해제가 시간을 넘기면 콜백을 남겨 두고 다음 시작이 다시 해제한다.
     */
    override suspend fun end() {
        sessionMutex.withLock {
            preparingGps = false
            try {
                stopRealtime()
                flushQuietly()
                val ended = CompletableDeferred<Unit>()
                endedSignal = ended
                // 종료 요청 응답과 끝남 업데이트를 합쳐 기다린다. 종료 요청이 응답하지 않아도 이 안에서 끝낸다.
                val completed =
                    withTimeoutOrNull(ENDED_WAIT_MS) {
                        client.endExercise()
                        ended.await()
                        true
                    }
                if (completed == null) logger.warning("운동 종료 응답이나 끝남 업데이트를 받지 못함")
            } finally {
                endedSignal = null
                sessionActive = false
                emitEnd()
                clearWithin(CLEAR_WAIT_MS)
            }
        }
    }

    /** WATCH 단독 종료. 기록은 이미 확정했으므로 끝남 업데이트를 기다리지 않는다. */
    suspend fun endStandalone() {
        sessionMutex.withLock {
            preparingGps = false
            try {
                stopRealtime()
                client.endExercise()
            } finally {
                sessionActive = false
                emitEnd()
                clearCallback()
            }
        }
    }

    private suspend fun flushQuietly() {
        try {
            val flushed =
                withTimeoutOrNull(FLUSH_WAIT_MS) {
                    client.flushAsync().await()
                    true
                }
            if (flushed == null) logger.warning("운동 값 내보내기 시간 초과")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            logger.warning("운동 값 내보내기 실패: ${error.javaClass.simpleName}")
        }
    }

    private suspend fun clearWithin(timeoutMs: Long) {
        val registered = callback ?: return
        withContext(NonCancellable) {
            try {
                val cleared =
                    withTimeoutOrNull(timeoutMs) {
                        client.clearUpdateCallbackAsync(registered).await()
                        true
                    }
                if (cleared == true) callback = null else logger.warning("종료 뒤 콜백 해제 시간 초과, 다음 시작에서 다시 해제")
            } catch (error: Exception) {
                logger.warning("종료 뒤 콜백 해제 실패: ${error.javaClass.simpleName}")
            }
        }
    }

    private companion object {
        const val CADENCE_TRACE_TAG = "CadenceTrace"

        val logger: java.util.logging.Logger =
            java.util.logging.Logger
                .getLogger(WearExerciseSensor::class.java.name)

        // 기존 359에서 사용한 준비 API 응답 상한. GPS fix 대기 시간이 아니며 실기기 검증 후 조정한다.
        const val PREPARE_REQUEST_TIMEOUT_MS = 15_000L
        const val REGISTRATION_TIMEOUT_MS = 3_000L
        const val SAMPLE_BUFFER = 256

        // 끝날 때 마지막 묶음(1분 넘는 심박·케이던스)이 한꺼번에 와도 버리지 않게 넉넉히 둔다.
        const val EVENT_BUFFER = 4_096

        // PHONE_WATCH 종료는 메시지 큐 안에서 돌므로 합쳐 5초를 넘지 않게 한다(테스트로 고정).
        const val FLUSH_WAIT_MS = 1_500L
        const val ENDED_WAIT_MS = 2_500L
        const val CLEAR_WAIT_MS = 1_000L

        // 남은 운동을 끝내고 다시 시작하는 데 필요한 시간(끝남 대기·해제·등록 확인·시작 요청, 초안 값).
        // 휴대폰의 시작 확인 10초 안에 이만큼 남지 않았으면 다시 시도하지 않는다.
        const val RETRY_BUDGET_NANOS = (ENDED_WAIT_MS + CLEAR_WAIT_MS + REGISTRATION_TIMEOUT_MS + 1_000L) * 1_000_000L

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

    private sealed interface SensorEvent {
        data class Sample(
            val value: WearSensorSample,
            val session: Long,
        ) : SensorEvent

        // 시작이 확인된 운동 번호와 시작을 요청한 시각(ns).
        data class Confirmed(
            val session: Long,
            val startNanos: Long,
        ) : SensorEvent

        data object SessionEnded : SensorEvent
    }
}

/** 운동이 완전히 끝났다는 신호. 끝나는 중(ENDING)은 마지막 묶음이 아직 오기 전이라 넣지 않는다. */
internal fun isEndSignal(state: ExerciseState): Boolean = state.isEnded
