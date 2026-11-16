package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.assessment.MeasurementCalculator
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.Pause
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.Split
import com.learnrun.core.domain.model.run.TrackSegment
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.VoiceLog
import com.learnrun.core.domain.model.run.WeatherHour
import com.learnrun.core.domain.port.TrackingPatch
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.domain.report.DiscardOutcome
import com.learnrun.core.domain.report.ShortRunPolicy
import com.learnrun.core.domain.tracking.AltitudeSource
import com.learnrun.core.domain.tracking.CadenceDiagnostics
import com.learnrun.core.domain.tracking.CompletionEvaluator
import com.learnrun.core.domain.tracking.ContinuousMovingTracker
import com.learnrun.core.domain.tracking.EngineTick
import com.learnrun.core.domain.tracking.ExcludedReason
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.Geo
import com.learnrun.core.domain.tracking.GuidanceRequest
import com.learnrun.core.domain.tracking.GuidanceResult
import com.learnrun.core.domain.tracking.GuidanceSource
import com.learnrun.core.domain.tracking.GuidanceTicket
import com.learnrun.core.domain.tracking.HeadwindDetector
import com.learnrun.core.domain.tracking.HoldRestLimit
import com.learnrun.core.domain.tracking.LiveGpsState
import com.learnrun.core.domain.tracking.LiveRoute
import com.learnrun.core.domain.tracking.LiveRouteCurrent
import com.learnrun.core.domain.tracking.LiveRouteGap
import com.learnrun.core.domain.tracking.LiveRouteGapKind
import com.learnrun.core.domain.tracking.LiveRouteKilometer
import com.learnrun.core.domain.tracking.LiveRoutePoint
import com.learnrun.core.domain.tracking.LocationAvailability
import com.learnrun.core.domain.tracking.LocationFilter
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.MetronomeSetting
import com.learnrun.core.domain.tracking.MetronomeView
import com.learnrun.core.domain.tracking.MonotonicClock
import com.learnrun.core.domain.tracking.MotionDetector
import com.learnrun.core.domain.tracking.PaceCoach
import com.learnrun.core.domain.tracking.PolicyDecision
import com.learnrun.core.domain.tracking.PolicyInput
import com.learnrun.core.domain.tracking.PressureAltitude
import com.learnrun.core.domain.tracking.Remaining
import com.learnrun.core.domain.tracking.RestRule
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.domain.tracking.RunPolicy
import com.learnrun.core.domain.tracking.RunSample
import com.learnrun.core.domain.tracking.RunSessionRecord
import com.learnrun.core.domain.tracking.RunSessionSnapshot
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.domain.tracking.RunSessionStore
import com.learnrun.core.domain.tracking.SplitCalculator
import com.learnrun.core.domain.tracking.StepReading
import com.learnrun.core.domain.tracking.TrackingCue
import com.learnrun.core.domain.tracking.TrackingPhrases
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.domain.tracking.VoiceGuidance
import com.learnrun.core.domain.tracking.WatchLiveSample
import com.learnrun.core.domain.tracking.gap.AltitudeSmoother
import com.learnrun.core.domain.tracking.gap.GapPoint
import com.learnrun.core.domain.tracking.gap.LiveGapWindow
import com.learnrun.core.domain.watch.WatchStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import java.time.Instant
import kotlin.math.ceil
import kotlin.math.exp

/**
 * 006 달리기 엔진(plan, research 3~9·13절). 위치·센서 입력을 합쳐 시간·거리·페이스·구간을 계산하고, 정책을 부르고, 10초마다 중간 저장한다.
 * 시간은 모두 elapsedRealtime 차이로 잰다(FR-011). 기록 시각은 기준 wall clock + elapsedRealtime 차이다.
 *
 * 스레드 안전하지 않다. [RunEngineRunner]가 한 스레드에서만 부른다. 테스트는 같은 메서드를 순서대로 불러 재생한다.
 */
class RunEngine(
    private val context: RunContext,
    session: RunSessionRecord,
    restored: Tracking?,
    private val policy: RunPolicy,
    private val policyInput: PolicyInput,
    private val config: TrackingRuleConfig,
    private val clock: Clock,
    private val monotonic: MonotonicClock,
    private val store: RunSessionStore,
    private val voice: VoiceGuidance,
    private val drainVoiceLogs: () -> List<VoiceLog>,
    private val holder: ActiveRunSessionHolder,
    // 종료 확정 전에 큐에 남은 안내(위치 잃음 등)가 재생을 시작할 때까지 기다린다. 그래야 그 발화가 로그에 남는다.
    private val awaitVoiceStarted: suspend () -> Unit = {},
    // 휴대폰 걸음 센서가 있고 동작·피트니스 권한이 있으면 true(FR-014).
    phoneCadenceAvailable: Boolean = false,
    // 한국어 TTS를 쓸 수 없으면 true. 화면에 한 번 알린다.
    private val voiceUnavailable: () -> Boolean = { false },
    // 일시정지 30분째 "달리기를 끝낼까요?" 알림(FR-032).
    private val onPauseLong: () -> Unit = {},
    // 재개·종료 때 30분 알림을 지운다.
    private val onPauseLongDismiss: () -> Unit = {},
    private val cadenceDiagnostics: CadenceDiagnostics = CadenceDiagnostics(),
    // 워밍업 3분을 못 채운 기록을 종료 저장 직후 지운다(009 FR-006, 2026-11-06). null이면 지우지 않고 결과 화면으로 보낸다.
    private val discardShortRun: (suspend (RunId) -> DomainResult<DiscardOutcome>)? = null,
    // 버티기 쉬는 시간 제한 알림(FR-044). 음성과 따로 진동으로도 알린다.
    private val onRestAlert: (HoldRestLimit.Alert) -> Unit = {},
) {
    private var session = session
    private var state = session.state
    private var pauseKind = session.pauseKind
    private var pausedAt = session.pausedAt
    private var elapsedMs = session.elapsedMs
    private var movingMs = session.movingMs
    private var distanceMeters = session.distanceMeters
    private var goalCompletedAt = session.goalCompletedAt

    // 기록 시각 = baseWall + (elapsedRealtime − baseNanos). 이어 달리기 뒤에는 다시 잡는다.
    private var baseWall: Instant = session.startedAt
    private var baseNanos: Long = session.startElapsedNanos
    private var lastTickNanos: Long = session.lastCheckpointElapsedNanos
    private var lastCheckpointNanos: Long = session.lastCheckpointElapsedNanos

    private val filter = LocationFilter(config)
    private val motion = MotionDetector(config)
    private val splits = SplitCalculator()
    private val tracker =
        ContinuousMovingTracker.forRun(
            context.kind,
            context.goalSnapshot,
            context.start.journeyKind,
            context.start.targetDistanceMeters,
        )

    // 버티기 쉬는 시간 제한(FR-044). 쉬기 시작한 시각은 멈춤이 시작된 때와 일시정지를 누른 때 중 먼저다.
    private val restLimit = HoldRestLimit.forRun(tracker, config)
    private var restSince: Instant? = null

    // 쉬는 시간 제한으로 끝났는지. 3분 미만이라 저장하지 않았을 때 홈 안내를 "30초 넘게 멈춰 끝났어요"로 고른다.
    private var restTimedOut = false

    // 멈춤 후보의 거리는 완료·최장값·체크포인트에 넣기 전에 이동 여부를 확인한다.
    private data class PendingDistance(
        val atNanos: Long,
        val meters: Double,
    )

    private val pendingDistances = ArrayDeque<PendingDistance>()
    private var firstSlowDistanceNanos: Long? = null
    private val gapWindow = LiveGapWindow(config)
    private val smoother = AltitudeSmoother()
    private val cadence = CadenceTracker(context.mode, phoneCadenceAvailable, config, restored, session.stepCounterBase, cadenceDiagnostics)
    private val paceCoach = PaceCoach(config).also { it.restore(session.paceCoachState) }

    // 중단·만료 뒤 늦게 도착한 발화 결과도 원래 문구에 연결한다. 결과가 유실돼도 보관 개수는 제한한다.
    private val paceRequests = linkedMapOf<GuidanceTicket, GuidanceRequest>()
    private var requestingPace = false
    private val immediateGuidanceResults = mutableListOf<GuidanceResult>()

    // 큐 스레드는 엔진 필드를 직접 조합하지 않고 엔진이 갱신한 재생 허용 값만 읽는다.
    @Volatile private var pacePlaybackAllowed = false
    internal val guidanceResults get() = voice.results
    private val headwind = HeadwindDetector(context.weather, config)
    private val targetDistance =
        CompletionEvaluator.targetDistance(
            context.kind,
            context.goalSnapshot,
            context.start.targetDistanceMeters,
            context.start.journeyKind,
        )

    // 종료 때 tracking 전체를 만들려고 달리는 동안 모두 들고 있는다. 6시간(21,600점)도 수 MB다.
    private val routePoints = restored?.routePoints.orEmpty().toMutableList()
    private val allSplits = restored?.splits.orEmpty().toMutableList()
    private val pauses = restored?.pauses.orEmpty().toMutableList()
    private val segments = restored?.segments.orEmpty().toMutableList()
    private val voiceLogs = restored?.voiceLogs.orEmpty().toMutableList()
    private val gapPoints = mutableListOf<GapPoint>()
    private var savedPoints = routePoints.size
    private var savedSplits = allSplits.size
    private val unsavedLogs = mutableListOf<VoiceLog>()

    // 달리기 화면 지도용 경로(017). 저장한 점과 같은 순서이고 원본 routePoints는 바꾸지 않는다.
    // 복원한 점은 저장 당시 페이스 상태를 모르므로 기본 경로색으로 그린다(017 data-model 5절).
    private val livePoints = restored?.let { LiveRouteRestore.points(it.routePoints, config) }.orEmpty().toMutableList()
    private val liveKilometers = restored?.let { LiveRouteRestore.kilometers(it, livePoints, config) }.orEmpty().toMutableList()
    private var liveHeading: Double? = null

    // 진행 방향을 잰 기준점. 여기서 충분히 멀어졌을 때만 방향을 바꾼다.
    private var headingAnchor: LiveRoutePoint? = null
    private var publishedCurrent: LiveRouteCurrent? = null

    private var lastFix: LocationFix? = null

    // 신호 불량이 열린 순간의 움직인 시간. 끊긴 동안 지도 말풍선에 고정해 보인다(S15P31E104-602).
    private var signalLostAtMovingMs: Long? = null
    private var lastMotion: MotionDetector.Result? = null
    private var emaSpeed: Double? = null
    private var baroOffset: Double? = null
    private var lastBaroAltitude: Double? = null
    private var altitudeSource = AltitudeSource.GNSS
    private var latestSteps: Double? = null

    private var policyState = policy.decodeState(session.policyState, policyInput, context.start)
    private var decision: PolicyDecision = policy.onEvent(policyState, RunEvent.Started(context.runId))
    private var pendingFinish: FinishReason? = null

    private var finalTracking: Tracking? = null

    // 종료 직전 중간 저장이 실패했으면 그 시각. 재시도 때 먼저 다시 써야 확정 전에 죽어도 마지막 진행분까지 복구한다.
    private var unsavedFinishNanos: Long? = null

    // 처음 종료를 시작한 사유. 재시도는 이 사유로 한다.
    private var finishReason: FinishReason? = session.finishReason

    // finish·retryFinish는 음성 대기·저장에서 suspend한다. 한 스레드라도 그 사이 다른 호출이 끼어들지 않게 묶는다.
    private val finishLock = Mutex()
    private var finishSaveError: DomainError? = null

    // 목표 절반 안내·마지막 10초 카운트다운(FR-043). 절반은 저장된 최장값으로 판단해 이어 달리기 뒤 다시 내지 않는다.
    private var halfAnnounced = false
    private var lastCountdown: Int? = null

    /** 종료 확정까지 끝났으면 true. */
    var finished: Boolean = false
        private set

    val currentState: RunSessionState get() = state

    /** 지금 메트로놈 설정. 시작·이어 가기 때 MetronomeController를 맞추는 데 쓴다. */
    val metronomeSetting: MetronomeSetting get() = session.metronome

    init {
        paceCoach.restoreFatigue(restored?.fatigueSignals.orEmpty())
        if (restored != null) gapPoints += TrackingFinalizer.gapPointsOf(restored.routePoints, movingMs, config)
        tracker.restore(session.currentContinuousMs, session.maxContinuousMovingMs, session.durationGoalAchieved)
        tracker.restoreDistance(session.currentContinuousDistanceMeters, session.maxContinuousDistanceMeters)
        val splitStart = allSplits.sumOf { it.movingMs }
        splits.restore(session.nextSplitIndex, splitStart, distanceMeters, movingMs)
        policyState = decision.state
        halfAnnounced = goalCompletedAt != null || halfReached()
    }

    // ---------- 시작·이어 가기 ----------

    // 휴대폰+워치로 눌렀지만 워치 확인이 없어 휴대폰만으로 시작했다(013 FR-012). 화면 안내에만 쓴다.
    private var watchStartFailed = false

    fun markWatchStartFailed() {
        watchStartFailed = true
    }

    /** FGS가 올라온 뒤 부른다. */
    suspend fun begin() {
        state = RunSessionState.RUNNING
        filter.begin(now())
        // 음성 큐는 snapshot이 있어야 진행 중 run으로 보고 요청을 받는다. 안내보다 먼저 낸다.
        publish(sampleAt(now()))
        publishRoute()
        announceCadenceUnavailable()
        // 생성 때 Started로 받은 정책 안내(003 측정 안내 등)를 FGS가 올라온 지금 요청한다. 생성자에서는 상태만 받아 두었다.
        decision.voice.forEach { voice.request(it) }
        emit(RunEvent.Started(context.runId))
        checkpoint(now())
    }

    /**
     * 앱이 꺼졌다 다시 열려 이어 간다(research 13절). 공백은 APP_GAP 구간으로 남기고 이동 시간·거리에 넣지 않는다.
     * [gapMs]는 마지막 저장부터 지금까지다. 같은 boot면 elapsedRealtime, 아니면 wall clock으로 잰 값이다.
     */
    suspend fun resumeAfterGap(gapMs: Long) {
        val nowNanos = now()
        val nowWall = clock.now()
        val gapStart = nowWall.minusMillis(gapMs)
        baseWall = nowWall
        baseNanos = nowNanos
        lastTickNanos = nowNanos
        lastCheckpointNanos = nowNanos
        // 재부팅하면 단조 시각이 0부터 다시 가므로 페이스 안내 반복 간격 기준을 옮긴다.
        paceCoach.shiftClock(nowNanos / NANOS_PER_MS - (session.lastCheckpointElapsedNanos / NANOS_PER_MS + gapMs))
        elapsedMs += gapMs
        session = session.copy(appGapMs = session.appGapMs + gapMs)
        // 공백 앞에서 열려 있던 멈춤·신호 불량은 공백 시작에서 끝낸다. 판정을 새로 시작하므로 이어 닫을 수 없다(S15P31E104-569).
        closeSegment(TrackSegmentKind.STOPPED_EXCLUDED, gapStart)
        closeSegment(TrackSegmentKind.SIGNAL_LOST, gapStart)
        segments += TrackSegment(nextSegmentSeq(), TrackSegmentKind.APP_GAP, gapStart, nowWall, null, null, false)
        tracker.onAppGap(
            gapMs,
            assessment = context.kind == RunKind.ASSESSMENT,
            limitMs = config.assessmentGapLimitMs,
            restLimitMs = config.holdRestLimitMs,
        )
        clearPendingDistances()
        filter.begin(nowNanos)
        motion.reset()
        // 일시정지한 채 꺼졌으면 일시정지 시각부터 쉰 시간으로 다시 센다.
        restSince = null
        breakHeadwind(gapStart)
        gapWindow.reset()
        smoother.reset()
        state = if (pauseKind != null) RunSessionState.PAUSED else RunSessionState.RUNNING
        emit(RunEvent.Started(context.runId))
        publish(sampleAt(nowNanos))
        publishRoute()
        checkpoint(nowNanos)
    }

    // ---------- 입력 ----------

    fun onLocation(fix: LocationFix) {
        if (state == RunSessionState.FINISHING || fix.elapsedRealtimeNanos < baseNanos) return
        val outcome = filter.accept(fix, stopped = motion.stopped)
        outcome.event?.let { onSignalEvent(it) }
        if (!outcome.store) return
        lastFix = fix
        // 정확도 추정이 나쁜 속도는 현재 페이스 평균에 넣지 않는다(T188).
        config.reliableSpeedMps(fix)?.let { updateEma(it, fix.elapsedRealtimeNanos) }
        val altitude = altitudeOf(fix)
        routePoints +=
            RoutePoint(routePoints.size, wallAt(fix.elapsedRealtimeNanos), fix.latitude, fix.longitude, altitude, fix.accuracyMeters)
        addLivePoint(fix)
        // 거리에서 뺀 점(정확도 나쁨·멈춤)도 지도에는 그린다.
        if (!outcome.counted || state != RunSessionState.RUNNING) {
            publishRoute()
            return
        }
        distanceMeters += outcome.distanceMeters
        if (tracker.distanceEnabled && outcome.distanceMeters > 0.0) {
            pendingDistances.addLast(PendingDistance(fix.elapsedRealtimeNanos, outcome.distanceMeters))
        }
        splits.add(distanceMeters, movingMs).forEach { onSplit(it) }
        altitude?.let {
            val point = GapPoint(distanceMeters, it, movingMs)
            gapPoints += point
            gapWindow.add(point)
        }
        headwind
            .add(HeadwindDetector.Point(wallAt(fix.elapsedRealtimeNanos), fix.latitude, fix.longitude, distanceMeters))
            .forEach { onHeadwind(it) }
        checkDistanceGoal(fix.elapsedRealtimeNanos)
        publishRoute()
    }

    fun onPressure(reading: PressureAltitude) {
        lastBaroAltitude = reading.altitudeMeters
    }

    /** 달리는 중 바뀐 바람 입력(015 시뮬레이터). 맞바람 판정에만 쓰고 기록의 날씨는 시작 값 그대로 둔다. */
    fun onWeather(weather: List<WeatherHour>) {
        headwind.replaceWeather(weather)
    }

    /** 휴대폰 걸음 카운터. 케이던스와 멈춤 판정의 걷기 보호에 쓴다. */
    fun onSteps(reading: StepReading) {
        latestSteps = reading.totalSteps
        cadence.onSteps(reading)
    }

    /** 013 워치 실시간 케이던스·심박. */
    fun onWatch(sample: WatchLiveSample) {
        if (sample.cadenceSpm !=
            null
        ) {
            cadenceDiagnostics.received("phone_engine", monotonic.elapsedRealtimeNanos(), sample.elapsedRealtimeNanos)
        }
        cadence.onWatch(sample)
    }

    fun onWatchStatus(status: WatchStatus) {
        cadence.onWatchStatus(status)
    }

    fun onFatigueSignal(signal: FatigueSignal) {
        if (state == RunSessionState.FINISHING) return
        // 열린 피로·과강도 신호와 종료 뒤 여유 시간에는 가속을 권하지 않는다(FR-018).
        paceCoach.onFatigueSignal(signal, now() / NANOS_PER_MS)
        apply(policy.onExternalSignal(policyState, signal))
    }

    /** 음성 큐 결과도 runner의 엔진 스레드에서 처리해 실제 발화 기준으로 간격을 센다. */
    internal fun onGuidanceResult(result: GuidanceResult) {
        // 설정 꺼짐 등의 즉시 생략 결과가 request 반환보다 먼저 도착해도 ticket 연결 뒤 처리한다.
        if (requestingPace) {
            immediateGuidanceResults += result
            return
        }
        val receivedMs = now() / NANOS_PER_MS
        val atMs =
            if (result is GuidanceResult.Spoken) {
                receivedMs - Duration.between(result.at, clock.now()).toMillis().coerceAtLeast(0)
            } else {
                receivedMs
            }
        val request = paceRequests.remove(result.ticket)
        if (request != null) {
            paceCoach.onGuidanceResult(request, result, atMs)
        } else if (result is GuidanceResult.Spoken) {
            paceCoach.noteOtherGuidance(atMs)
        }
    }

    /** 위치 서비스가 꺼지면 기록을 멈추고 이유를 남긴다(FR-008). */
    suspend fun onAvailability(availability: LocationAvailability) {
        if (availability != LocationAvailability.OFF || state == RunSessionState.FINISHING) return
        voice.request(
            GuidanceRequest(TrackingPhrases.LOCATION_LOST, GuidanceSource.ASSESSMENT, expiresAfterMs = config.defaultCueExpiresMs),
        )
        emit(RunEvent.LocationUnavailable)
        finish(FinishReason.LOCATION_OFF)
    }

    /** 배터리가 15% 아래로 처음 내려가면 한 번 알린다(FR-009). 기록은 계속한다. */
    suspend fun onBatteryLevel(percent: Int) {
        if (percent >= config.batteryLowPercent || session.warnings.batteryLow || state == RunSessionState.FINISHING) return
        voice.request(
            GuidanceRequest(
                TrackingPhrases.BATTERY_LOW,
                GuidanceSource.TRACKING,
                priority = LOW_PRIORITY,
                expiresAfterMs = config.defaultCueExpiresMs,
            ),
        )
        session = session.copy(warnings = session.warnings.copy(batteryLow = true))
        checkpoint(now())
    }

    /** 코칭 음소거(FR-041). [PaceCoach] 상태에 담아 이어 달리기에도 유지한다. */
    suspend fun setCoachingMuted(muted: Boolean) {
        if (state == RunSessionState.FINISHING || paceCoach.muted == muted) return
        paceCoach.muted = muted
        publish(sampleAt(now()))
        checkpoint(now())
    }

    /** 메트로놈 켜기·끄기·목표가 바뀌면 저장한다(data-model 4절). */
    suspend fun setMetronome(setting: MetronomeSetting) {
        if (state == RunSessionState.FINISHING) return
        session = session.copy(metronome = setting)
        publish(sampleAt(now()))
        checkpoint(now())
    }

    // ---------- 1초 tick ----------

    /** 1초마다 부른다. 정책을 부르고 1Hz 샘플과 snapshot을 내고 10초마다 중간 저장한다. */
    suspend fun tick() {
        if (state == RunSessionState.FINISHING) return
        val nowNanos = now()
        advance(nowNanos)
        // 1초 tick에는 이번 초 샘플을 넘긴다. 예약 tick(wake)은 샘플 없이 부른다.
        val measured = sampleAt(nowNanos)
        apply(policy.onTick(policyState, engineTick(nowNanos, measured)))
        announceHalf()
        announceCountdown()
        coachPace(nowNanos)
        checkPauseTimeout(nowNanos)
        checkRestLimit(nowNanos)
        // 측정값은 정책 호출 전과 같다. 정책·페이스 코치가 바꾼 구간 태그와 페이스 상태만 새로 채운다.
        val sample = measured.copy(policyTag = decision.policyTag, paceState = paceState())
        holder.emit(sample)
        publish(sample)
        // 멈춤·일시정지는 tick에서 바뀐다. 지금 위치 표시(방향·GPS 상태)가 달라졌을 때만 경로를 다시 낸다.
        if (liveCurrent() != publishedCurrent) publishRoute()
        if (nowNanos - lastCheckpointNanos >= config.checkpointIntervalMs * NANOS_PER_MS) checkpoint(nowNanos)
        pendingFinish?.let { finish(it) }
    }

    /** 정책이 예약한 이동 시간에 한 번 더 부른다. 샘플은 내지 않는다. */
    suspend fun wake() {
        if (state == RunSessionState.FINISHING) return
        val nowNanos = now()
        advance(nowNanos)
        apply(policy.onTick(policyState, engineTick(nowNanos)))
        // 숫자는 바뀌는 순간에 맞춰 읽는다. 절반 안내는 1초 tick으로 충분해 여기서 부르지 않는다.
        announceCountdown()
        publish(sampleAt(nowNanos))
        pendingFinish?.let { finish(it) }
    }

    /** 다음 1초 tick 전에 [wake]를 불러야 하면 그때까지 ms. 정책 예약과 카운트다운 숫자가 바뀌는 순간 중 이른 쪽이다. */
    fun nextWakeDelayMs(): Long? {
        if (state != RunSessionState.RUNNING) return null
        val sinceTick = (now() - lastTickNanos) / NANOS_PER_MS
        val policyDelay = decision.wakeAtMovingMs?.let { it - movingMs - sinceTick }
        val countdownDelay = countdownRemainingMs()?.let { nextCountdownDelay(it - sinceTick) }
        return listOfNotNull(policyDelay, countdownDelay).filter { it in 1 until SECOND_MS }.minOrNull()
    }

    /**
     * 남은 시간 [remainingMs]에서 다음 카운트다운 숫자(또는 0초 목표 달성)까지 ms. 화면 남은 시간(초 올림)이 바뀌는 순간과 같다.
     * 이동이 이어진다고 보고 계산하며, 그 사이 멈추면 깨어나서 다시 판단한다.
     */
    private fun nextCountdownDelay(remainingMs: Long): Long? {
        if (remainingMs <= 0) return null
        val windowMs = TrackingPhrases.COUNTDOWN_FROM * SECOND_MS
        if (remainingMs > windowMs) return remainingMs - windowMs
        return remainingMs - (ceil(remainingMs / SECOND_MS.toDouble()).toLong() - 1) * SECOND_MS
    }

    private fun advance(nowNanos: Long) {
        val previousTickNanos = lastTickNanos
        val dt = ((nowNanos - lastTickNanos) / NANOS_PER_MS).coerceAtLeast(0)
        lastTickNanos = nowNanos
        elapsedMs += dt
        filter.tick(nowNanos)?.let { onSignalEvent(it) }
        if (state != RunSessionState.RUNNING) {
            // 일시정지하면 워치에도 PAUSE를 보내 측정이 멈춘다.
            cadence.tick(nowNanos, wallAt(nowNanos), excluded = true, watchPaused = state == RunSessionState.PAUSED)
            return
        }
        val speed = freshSpeed(nowNanos)
        val result = motion.update(nowNanos / NANOS_PER_MS, speed, latestSteps)
        lastMotion = result
        when (val transition = result.transition) {
            is MotionDetector.Transition.Stopped -> onStopped(transition.startedAtMs * NANOS_PER_MS, previousTickNanos)
            is MotionDetector.Transition.Resumed -> onMoving(transition.resumedAtMs * NANOS_PER_MS, previousTickNanos)
            null -> Unit
        }
        // 멈춘 동안은 움직인 시간을 늘리지 않는다. 화면 타이머가 같이 멈춘다(019 FR-007).
        if (!motion.stopped) movingMs += dt
        confirmContinuousDistance(nowNanos, speed)
        if (!motion.stopped && tracker.add(dt)) reachGoal(nowNanos)
        cadence.tick(nowNanos, wallAt(nowNanos), excluded = motion.stopped || filter.signalLost)
    }

    // 휴대폰만인데 케이던스를 못 재면 시작 때 한 번 알린다. 이어 달리기 뒤에는 다시 알리지 않는다(FR-014).
    private fun announceCadenceUnavailable() {
        if (!cadence.unavailable || session.warnings.noCadence) return
        voice.request(
            GuidanceRequest(
                TrackingPhrases.CADENCE_UNAVAILABLE,
                GuidanceSource.TRACKING,
                priority = LOW_PRIORITY,
                expiresAfterMs = config.defaultCueExpiresMs,
            ),
        )
        session = session.copy(warnings = session.warnings.copy(noCadence = true))
    }

    // ---------- 멈춤·신호 ----------

    /**
     * 멈춤 판정(T074). 시계는 멈추지 않고 멈춘 시각부터 STOPPED_EXCLUDED 구간을 열어 판정에서 뺀다(FR-031).
     * 측정도 같다. 연속 구간은 여정 종류가 없는 이전 시작 조건에서만 끝낸다. 늘리기·버티기는 이어 세고,
     * 멈춤으로 확정되기 전에 더한 시간([previousTickNanos]까지)을 되돌려 쉰 시간이 이어 달린 시간에 들어가지 않게 한다(FR-038, 2026-11-12).
     */
    private fun onStopped(
        sinceNanos: Long,
        previousTickNanos: Long,
    ) {
        interruptPace()
        commitDistancesBefore(sinceNanos)
        if (tracker.restRule != RestRule.BREAK) tracker.retract(((previousTickNanos - sinceNanos) / NANOS_PER_MS).coerceAtLeast(0))
        tracker.onRest()
        clearPendingDistances()
        if (restSince == null) restSince = wallAt(sinceNanos)
        openSegment(TrackSegmentKind.STOPPED_EXCLUDED, wallAt(sinceNanos))
        emitAndDecide(RunEvent.StoppedExcludedStarted)
    }

    /**
     * 멈춘 채 일시정지하면 멈춤 구간을 일시정지 시각에 닫는다. 일시정지 동안에는 멈춤 시간을 세지 않고(019 FR-008),
     * 재개 때 판정을 처음부터 다시 하므로 열어 두면 닫힐 기회가 없다. 쉰 시간([restSince])은 그대로 이어 센다.
     */
    private fun endStopForPause(at: Instant) {
        if (!motion.stopped) return
        closeSegment(TrackSegmentKind.STOPPED_EXCLUDED, at)
        motion.reset()
        lastMotion = null
        emit(RunEvent.StoppedExcludedEnded)
    }

    // 30분 알림을 띄웠으면 지우고 다음 일시정지에서 다시 띄울 수 있게 한다.
    private fun dismissPauseLong() {
        if (!session.warnings.pauseLong) return
        session = session.copy(warnings = session.warnings.copy(pauseLong = false))
        onPauseLongDismiss()
    }

    /**
     * 일시정지 방치(FR-032, T075). 30분이면 "달리기를 끝낼까요?" 알림을 한 번 띄우고, 60분이면 일시정지 시작을 끝으로 자동 종료한다.
     * 화면이 꺼져 있어도 엔진 tick으로 판단한다.
     */
    private suspend fun checkPauseTimeout(nowNanos: Long) {
        val since = pausedAt ?: return
        if (state != RunSessionState.PAUSED) return
        val pausedFor = Duration.between(since, wallAt(nowNanos)).toMillis()
        if (pausedFor >= config.pauseAutoFinishMs) {
            pendingFinish = FinishReason.PAUSE_TIMEOUT
            return
        }
        if (pausedFor >= config.pauseLongNoticeMs && !session.warnings.pauseLong) {
            session = session.copy(warnings = session.warnings.copy(pauseLong = true))
            onPauseLong()
            checkpoint(nowNanos)
        }
    }

    // 신호 불량 동안은 멈춤·재개를 새로 판정하지 않는다. 달리던 중이면 이동 시간도 그대로 센다(S15P31E104-602).
    private fun freshSpeed(nowNanos: Long): Double? =
        lastFix
            ?.takeIf { !filter.signalLost && nowNanos - it.elapsedRealtimeNanos <= FRESH_FIX_NANOS }
            ?.let(config::motionSpeedMps)

    private fun onMoving(
        atNanos: Long,
        previousTickNanos: Long,
    ) {
        discardDistancesBefore(atNanos)
        // 재개로 확정되기까지 달린 시간(최대 3초)은 움직인 시간에 넣어 멈춘 시점부터 이어서 센다.
        // 멈춤 확정 전 느려진 몇 초는 이미 센 값이라 되돌리지 않는다. 화면 타이머가 뒤로 가지 않게 하기 위해서다(019 FR-007).
        movingMs += ((previousTickNanos - atNanos) / NANOS_PER_MS).coerceAtLeast(0)
        closeSegment(TrackSegmentKind.STOPPED_EXCLUDED, wallAt(atNanos))
        restSince = null
        emitAndDecide(RunEvent.StoppedExcludedEnded)
        // 이어 세는 여정은 재개로 확정되기까지 달린 시간도 이어 달린 시간에 넣는다. 멈춘 구간이 끝난 시각과 맞춘다.
        if (tracker.restRule != RestRule.BREAK && tracker.add(((previousTickNanos - atNanos) / NANOS_PER_MS).coerceAtLeast(0))) {
            reachGoal(previousTickNanos)
        }
    }

    // ---------- 버티기 쉬는 시간 제한(FR-044) ----------

    /** 버티기에서 멈춤·일시정지로 쉰 시간. 쉬고 있지 않거나 적용 대상이 아니거나 목표를 채웠으면 null. */
    private fun restedMs(at: Instant): Long? {
        if (!restLimit.enabled || goalCompletedAt != null) return null
        val resting = state == RunSessionState.PAUSED || (state == RunSessionState.RUNNING && motion.stopped)
        if (!resting) return null
        val since = restSince ?: pausedAt ?: return null
        // 다시 움직이기 시작했으면 재개로 확정될 때까지(3초) 쉰 시간을 더 세지 않는다. 30초 직전에 출발한 사람을 끝내지 않기 위해서다.
        val resumingAt =
            motion.pendingResumeSinceMs
                ?.takeIf { state == RunSessionState.RUNNING }
                ?.let { wallAt(it * NANOS_PER_MS) }
        val until = if (resumingAt != null && resumingAt < at) resumingAt else at
        return Duration.between(since, until).toMillis().coerceAtLeast(0)
    }

    private fun restRemainingMs(at: Instant): Long? = restLimit.remainingMs(restedMs(at))

    /**
     * 쉬기 시작하면 한 번 알리고, 남은 5초부터 숫자를 읽고, 30초가 되면 끝낸다. 알림마다 진동도 요청한다.
     * 멈춤은 `STOP`, 일시정지는 일시정지 시작을 끝으로 보는 `PAUSE_TIMEOUT`으로 끝낸다.
     */
    private fun checkRestLimit(nowNanos: Long) {
        val alert = restLimit.update(restedMs(wallAt(nowNanos))) ?: return
        when (alert) {
            HoldRestLimit.Alert.Started -> {
                voice.request(
                    GuidanceRequest(
                        phraseKey = TrackingPhrases.HOLD_REST_WARNING,
                        source = GuidanceSource.TRACKING,
                        priority = REST_PRIORITY,
                        expiresAfterMs = config.defaultCueExpiresMs,
                        isStillValid = { restedMs(wallAt(now())) != null },
                    ),
                )
            }

            is HoldRestLimit.Alert.Countdown -> {
                voice.request(
                    GuidanceRequest(
                        phraseKey = TrackingPhrases.countdown(alert.seconds),
                        source = GuidanceSource.TRACKING,
                        priority = REST_PRIORITY,
                        expiresAfterMs = SECOND_MS,
                        isStillValid = { restRemainingMs(wallAt(now()))?.let { ceil(it / SECOND_MS.toDouble()).toInt() } == alert.seconds },
                    ),
                )
            }

            HoldRestLimit.Alert.TimedOut -> {
                voice.request(
                    GuidanceRequest(
                        phraseKey = TrackingPhrases.HOLD_REST_TIMEOUT,
                        source = GuidanceSource.TRACKING,
                        priority = REST_PRIORITY,
                        expiresAfterMs = config.defaultCueExpiresMs,
                    ),
                )
                pendingFinish = if (state == RunSessionState.PAUSED) FinishReason.PAUSE_TIMEOUT else FinishReason.STOP
                restTimedOut = true
            }
        }
        onRestAlert(alert)
    }

    private fun onSignalEvent(event: LocationFilter.SignalEvent) {
        when (event) {
            is LocationFilter.SignalEvent.Lost -> {
                interruptPace()
                breakHeadwind(wallAt(event.sinceNanos))
                openSegment(TrackSegmentKind.SIGNAL_LOST, wallAt(event.sinceNanos))
                signalLostAtMovingMs = movingMs
                emitAndDecide(RunEvent.SignalLost)
            }

            is LocationFilter.SignalEvent.Recovered -> {
                signalLostAtMovingMs = null
                closeSegment(TrackSegmentKind.SIGNAL_LOST, wallAt(event.atNanos))
                emitAndDecide(RunEvent.SignalRecovered)
            }
        }
        // 위치 없이 tick에서 열린 신호 불량도 지도에 바로 보인다.
        publishRoute()
    }

    // ---------- 명령 ----------

    suspend fun pause() {
        if (state != RunSessionState.RUNNING) return
        val nowNanos = now()
        // 마지막 fix 뒤 정기 tick이 아직 없어도 여기서 확인된 거리를 먼저 반영한다.
        advance(nowNanos)
        val at = wallAt(nowNanos)
        state = RunSessionState.PAUSED
        interruptPace()
        pauseKind = PauseKind.MANUAL
        pausedAt = at
        pauses += Pause(at, null, PauseKind.MANUAL)
        endStopForPause(at)
        // 연속 구간은 이전 시작 조건에서만 끝낸다. 버티기는 쉬는 시간 제한으로 넘긴다(FR-038·FR-044).
        tracker.onRest()
        clearPendingDistances()
        if (restSince == null) restSince = at
        emitAndDecide(RunEvent.Paused(PauseKind.MANUAL))
        publish(sampleAt(nowNanos))
        checkpoint(nowNanos)
    }

    suspend fun resume() {
        if (state != RunSessionState.PAUSED) return
        val nowNanos = now()
        advance(nowNanos)
        val at = wallAt(nowNanos)
        closeOpenPause(at)
        state = RunSessionState.RUNNING
        pauseKind = null
        pausedAt = null
        restSince = null
        dismissPauseLong()
        motion.reset()
        emitAndDecide(RunEvent.Resumed)
        publish(sampleAt(nowNanos))
        checkpoint(nowNanos)
    }

    /**
     * 종료 확정(T039). tracking 전체를 만들어 001 `RunRepository.finish`로 쓰고 세션 행을 지운다.
     * 저장이 실패하면 FINISHING으로 남아 [retryFinish]로 다시 시도한다(FR-004).
     */
    suspend fun finish(reason: FinishReason): DomainResult<Unit> = finishLock.withLock { finishLocked(reason) }

    /** 종료 저장이 실패한 뒤 다시 시도한다. 사유는 처음 종료할 때의 값을 쓴다. */
    suspend fun retryFinish(): DomainResult<Unit> = finishLock.withLock { finishLocked(finishReason ?: FinishReason.USER) }

    private suspend fun finishLocked(requested: FinishReason): DomainResult<Unit> {
        if (finished) return DomainResult.Success(Unit)
        if (finalTracking != null) {
            // 첫 FINISH 전송이 끊김으로 실패했을 수 있다. 저장 재시도도 같은 종료 의도를 워치에 다시 알린다.
            emit(RunEvent.Finishing(finishReason ?: requested))
            unsavedFinishNanos?.let { if (checkpoint(it)) unsavedFinishNanos = null }
            return persist()
        }
        val reason = finishReason ?: requested
        finishReason = reason
        pendingFinish = null
        val nowNanos = now()
        // advance는 거리 보류분 확인도 수행한다. 확인된 최장값·완료를 저장한 뒤 종료한다.
        advance(nowNanos)
        state = RunSessionState.FINISHING
        interruptPace()
        // 끝난 달리기를 두고 끝낼지 묻는 알림이 남지 않게 한다.
        if (session.warnings.pauseLong) onPauseLongDismiss()
        emit(RunEvent.Finishing(reason))
        publish(sampleAt(nowNanos))
        awaitVoiceStarted()
        // 최종 요약 검증·확정이 실패해도 마지막 10초 이후의 유효한 진행분은 복구할 수 있게 먼저 쓴다.
        if (!checkpoint(nowNanos)) unsavedFinishNanos = nowNanos
        finalTracking = buildFinal(reason, nowNanos)
        return persist()
    }

    private fun buildFinal(
        reason: FinishReason,
        nowNanos: Long,
    ): Tracking {
        val endedAt = if (reason == FinishReason.PAUSE_TIMEOUT) pausedAt ?: wallAt(nowNanos) else wallAt(nowNanos)
        // 마지막 50m 이상 잔여 구간도 맞바람을 판정한다. 끝난 뒤라 안내는 하지 않는다.
        headwind.finish().forEach { onHeadwind(it, speak = false) }
        drain()
        val base =
            Tracking.empty().copy(
                elapsedMs = elapsedMs,
                movingMs = movingMs,
                maxContinuousMovingMs = tracker.maxContinuousMovingMs,
                maxContinuousDistanceMeters = tracker.maxContinuousDistanceMeters,
                durationGoalAchieved = tracker.goalAchieved,
                distanceMeters = distanceMeters,
                routePoints = routePoints.toList(),
                splits = allSplits.toList(),
                cadenceSamples = cadence.samples.toList(),
                stepCount = cadence.stepCount,
                heartRateSamples = cadence.heartRateSamples,
                cadenceValid = cadence.valid,
                pauses = pauses.toList(),
                weather = context.weather,
                voiceLogs = voiceLogs.toList(),
                segments = segments.toList(),
                goalCompletedAt = goalCompletedAt,
            )
        val final =
            TrackingFinalizer.finalize(
                base = base,
                context = context,
                endedAt = endedAt,
                reason = reason,
                restSplit = splits.finish(distanceMeters, movingMs),
                gapSplits = TrackingFinalizer.gapSplitsOf(gapPoints, config),
                config = config,
            )
        return policy.finalize(policyState, final, reason).tracking
    }

    private suspend fun persist(): DomainResult<Unit> {
        val tracking = finalTracking ?: return DomainResult.Success(Unit)
        val reason = finishReason ?: FinishReason.USER
        session = session.copy(state = RunSessionState.FINISHING, finishReason = reason)
        finishSaveError = null
        publish(sampleAt(now()))
        // 009 짧은 기록은 사용자가 보관할지 답할 때까지 서버 전송을 보류한다. 종료 tracking과 한 트랜잭션에 쓴다(FR-006).
        val holdUpload = ShortRunPolicy.shouldHold(context.kind, tracking)
        // Room 예외도 저장 실패로 보고 FINISHING으로 남겨 다시 시도한다(FR-004).
        val result = guarded { store.finish(session, TrackingResult(tracking), holdUpload) }
        if (result is DomainResult.Success) {
            finished = true
            emit(RunEvent.Finished(context.runId))
            // finished가 서면 runner 루프가 끝나며 자식 코루틴을 취소한다. 위치가 꺼져 자식에서 끝낸 경우에도
            // 짧은 기록 지우기와 세션 정리가 끊기지 않게 한다(S15P31E104-582).
            withContext(NonCancellable) {
                // 시작 실패는 시작한 쪽이 실패로 받는다. 결과 화면으로 보내지 않는다.
                if (reason != FinishReason.START_FAILED) {
                    if (discardIfTooShort(tracking)) {
                        holder.markDiscarded(context.runId, restTimeout = restTimedOut)
                    } else {
                        holder.markFinished(context.runId, context.kind)
                    }
                }
                holder.clear()
            }
        } else if (result is DomainResult.Failure) {
            finishSaveError = result.error
            publish(sampleAt(now()))
        }
        return result
    }

    /**
     * 워밍업(3분)을 못 채운 기록은 저장하지 않는다(009 FR-006, 2026-11-06). hold 행과 함께 쓴 직후 로컬에서 지운다.
     * 지우지 못했으면(이미 서버 반영·hold 없음) 평소처럼 결과 화면으로 보내 저장 여부를 묻는다.
     */
    private suspend fun discardIfTooShort(tracking: Tracking): Boolean {
        val discard = discardShortRun ?: return false
        if (!ShortRunPolicy.shouldDiscard(context.kind, tracking)) return false
        val outcome =
            try {
                // 시간이 넘으면 지우지 못한 것으로 보고 결과 화면에서 저장 여부를 묻는다. 트랜잭션은 취소되며 되돌려진다.
                withTimeoutOrNull(DISCARD_TIMEOUT_MS) { discard(context.runId) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        return outcome is DomainResult.Success && outcome.value == DiscardOutcome.DISCARDED
    }

    private suspend fun guarded(block: suspend () -> DomainResult<Unit>): DomainResult<Unit> =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            DomainResult.Failure(DomainError.Unavailable())
        }

    // ---------- 정책·목표 ----------

    private fun engineTick(
        nowNanos: Long,
        sample: RunSample? = null,
    ): EngineTick {
        val stoppedSinceMs = stoppedSinceMs()
        return EngineTick(
            at = wallAt(nowNanos),
            elapsedMs = elapsedMs,
            movingMs = movingMs,
            distanceMeters = distanceMeters,
            paused = state == RunSessionState.PAUSED,
            stoppedForMs = stoppedForMs(nowNanos),
            stoppedSince = stoppedSinceMs?.let { wallAt(it * NANOS_PER_MS) },
            currentContinuousMs = tracker.currentMs,
            signalLost = filter.signalLost,
            appGapMs = session.appGapMs,
            sample = sample,
            assessmentMovingMs =
                if (context.kind == RunKind.ASSESSMENT) {
                    MeasurementCalculator.movingMs(context.startedAt, wallAt(nowNanos), segments, pauses)
                } else {
                    null
                },
            goalCompleted = goalCompletedAt != null,
        )
    }

    // 달리는 중 멈춤이 시작된 단조 시각(ms). 일시정지 중이거나 움직이고 있으면 null이다.
    private fun stoppedSinceMs(): Long? = lastMotion?.stoppedSinceMs?.takeIf { motion.stopped && state == RunSessionState.RUNNING }

    private fun stoppedForMs(nowNanos: Long): Long = stoppedSinceMs()?.let { (nowNanos / NANOS_PER_MS - it).coerceAtLeast(0) } ?: 0

    private fun apply(next: PolicyDecision) {
        decision = next
        policyState = next.state
        next.voice.forEach { voice.request(it) }
        next.finish?.let { pendingFinish = it }
    }

    private fun emitAndDecide(event: RunEvent) {
        emit(event)
        if (state != RunSessionState.FINISHING) apply(policy.onEvent(policyState, event))
    }

    private fun reachGoal(nowNanos: Long) {
        if (goalCompletedAt != null) return
        goalCompletedAt = wallAt(nowNanos)
        interruptPace()
        // 다른 사유로 종료를 시작한 뒤(종료 직전 advance)에 확정된 목표는 완료 시각만 남긴다.
        // 정책을 다시 불러 GOAL 종료를 예약하거나 "마칠게요" 안내를 내지 않는다(FR-025).
        if (finishReason != null) {
            emit(RunEvent.GoalCompleted)
            return
        }
        emitAndDecide(RunEvent.GoalCompleted)
        onGoalCompleted()
    }

    private fun checkDistanceGoal(nowNanos: Long) {
        val target = targetDistance ?: return
        if (context.start.journeyKind == com.learnrun.core.domain.model.stage.JourneyKind.EXTEND) return
        // 거리 버티기는 확인된 연속 거리에서만 완료한다. 총 거리로 폴백하지 않는다.
        if (context.start.journeyKind == com.learnrun.core.domain.model.stage.JourneyKind.HOLD &&
            context.goalSnapshot.goal?.axis == Axis.DISTANCE
        ) {
            return
        }
        val distance = tracker.maxContinuousDistanceMeters ?: distanceMeters
        if (distance >= target) reachGoal(nowNanos)
    }

    private fun clearPendingDistances() {
        pendingDistances.clear()
        firstSlowDistanceNanos = null
    }

    private fun discardDistancesBefore(atNanos: Long) {
        while (pendingDistances.firstOrNull()?.let { it.atNanos < atNanos } == true) pendingDistances.removeFirst()
    }

    /** 보류 중인 거리 중 확실히 이동 구간인 부분만 반영한다. 완료 시각은 해당 위치 표본의 시각이다. */
    private fun commitDistancesBefore(exclusiveNanos: Long? = null) {
        while (pendingDistances.firstOrNull()?.let { exclusiveNanos == null || it.atNanos < exclusiveNanos } == true) {
            val sample = pendingDistances.removeFirst()
            if (tracker.addDistance(sample.meters)) reachGoal(sample.atNanos)
        }
    }

    private fun confirmContinuousDistance(
        nowNanos: Long,
        speedMps: Double?,
    ) {
        if (!tracker.distanceEnabled) return
        if (speedMps == null) {
            // 이동을 확인할 속도가 없으면 임의로 완료하지 않는다. 멈춤 확인 시간까지만 기다린다.
            discardDistancesBefore(nowNanos - config.stopHoldMs * NANOS_PER_MS + 1)
            if (pendingDistances.isEmpty()) firstSlowDistanceNanos = null
            return
        }
        if (motion.stopped) {
            firstSlowDistanceNanos = null
            // 재개 후보만 남긴다. 재개 확정 전에는 현재·최장 연속 거리가 늘지 않는다.
            val resumeSince = motion.pendingResumeSinceMs
            if (resumeSince == null) pendingDistances.clear() else discardDistancesBefore(resumeSince * NANOS_PER_MS)
            return
        }
        val pendingStop = motion.pendingStopSinceMs
        if (pendingStop != null) {
            commitDistancesBefore(pendingStop * NANOS_PER_MS)
            return
        }
        // 속도 중앙값이 느려지기 전 첫 표본도 보류한다.
        if (speedMps < config.stopSpeedKmh / 3.6) {
            firstSlowDistanceNanos = firstSlowDistanceNanos ?: lastFix?.elapsedRealtimeNanos ?: nowNanos
        } else {
            firstSlowDistanceNanos = null
        }
        commitDistancesBefore(firstSlowDistanceNanos)
    }

    /** "목표를 달성해서 러닝을 마칠게요" 한 번(FR-025). 정책이 이어서 GOAL로 끝낸다. 정책이 끈 달리기는 말하지 않는다. */
    private fun onGoalCompleted() {
        if (TrackingCue.GOAL_COMPLETED in decision.disableCues) return
        voice.request(GuidanceRequest(TrackingPhrases.GOAL_COMPLETED, GuidanceSource.TRACKING, expiresAfterMs = config.defaultCueExpiresMs))
    }

    // ---------- 절반 안내·카운트다운(FR-043) ----------

    /** 완료 판정 값과 목표. 연속 시간 → 연속 거리 → 달린 거리 순으로 완료 판정과 같은 값을 쓴다. */
    private fun goalProgress(): Pair<Double, Double>? {
        if (!context.kind.isStageRun) return null
        tracker.continuousGoalMs?.let { return (tracker.maxContinuousMovingMs ?: 0L).toDouble() to it.toDouble() }
        tracker.continuousDistanceGoalMeters?.let { return (tracker.maxContinuousDistanceMeters ?: 0.0) to it }
        return targetDistance?.let { distanceMeters to it }
    }

    private fun halfReached(): Boolean = goalProgress()?.let { (done, goal) -> goal > 0 && done * 2 >= goal } == true

    // 처음 절반을 넘을 때 한 번. 카운트다운 직전에 넘으면 말하지 않고 넘긴다.
    private fun announceHalf() {
        if (halfAnnounced || goalCompletedAt != null || !halfReached()) return
        halfAnnounced = true
        if (countdownQuiet()) return
        val remainingNow = remaining() ?: return
        val args = TrackingPhrases.halfArgs(remainingNow)
        voice.request(
            GuidanceRequest(
                phraseKey = TrackingPhrases.GOAL_HALF,
                source = GuidanceSource.TRACKING,
                args = args,
                expiresAfterMs = config.defaultCueExpiresMs,
                isStillValid = { goalCompletedAt == null },
                refreshArgs = { remaining()?.let(TrackingPhrases::halfArgs) ?: args },
            ),
        )
    }

    /** 시간 고정 스테이지 러닝을 이어 달리는 중이면 지금 연속 구간 기준 남은 시간. 멈춤·일시정지·완료 뒤에는 null. */
    private fun countdownRemainingMs(): Long? {
        if (!context.kind.isStageRun || goalCompletedAt != null || state != RunSessionState.RUNNING || motion.stopped) return null
        return tracker.remainingMs()?.takeIf { it > 0 }
    }

    private fun countdownNumber(): Int? =
        countdownRemainingMs()
            ?.let { ceil(it / SECOND_MS.toDouble()).toInt() }
            ?.takeIf { it <= TrackingPhrases.COUNTDOWN_FROM }

    // 숫자가 바뀌면 그 숫자만 요청한다. 재생할 때 이미 지난 숫자는 STALE로 버려 몰아서 읽지 않는다.
    private fun announceCountdown() {
        val number = countdownNumber()
        if (number == null) {
            lastCountdown = null
            return
        }
        if (lastCountdown?.let { number >= it } == true) return
        lastCountdown = number
        voice.request(
            GuidanceRequest(
                phraseKey = TrackingPhrases.countdown(number),
                source = GuidanceSource.TRACKING,
                expiresAfterMs = SECOND_MS,
                isStillValid = { countdownNumber() == number },
            ),
        )
    }

    // 카운트다운 앞 한 발화 길이(001 최대 3초)부터 끝날 때까지 다른 006 코칭 안내를 새로 내지 않는다. 카운트다운과 같은 조건(이어 달리는 중)에서만 막는다.
    private fun countdownQuiet(): Boolean = countdownRemainingMs()?.let { it <= COUNTDOWN_QUIET_MS } == true

    private fun onSplit(split: Split) {
        allSplits += split
        livePoints.lastOrNull()?.let { liveKilometers += LiveRouteKilometer(split.index + 1, it, split.paceSecPerKm) }
        val gapless = segments.none { it.kind == TrackSegmentKind.SIGNAL_LOST || it.kind == TrackSegmentKind.APP_GAP }
        emitAndDecide(RunEvent.SplitCompleted(split.index, split.paceSecPerKm, gapless))
        announceSplit(split)
    }

    // 1km 구간 안내(FR-016). 밀려도 버리지 않고 재생 직전 남은 값으로 문장을 다시 만든다(FR-020). 목표를 채운 뒤에는 하지 않는다(FR-025).
    private fun announceSplit(split: Split) {
        if (goalCompletedAt != null || TrackingCue.SPLIT_KM in decision.disableCues || countdownQuiet()) return
        val remainingNow = remaining() ?: return
        val km = split.index + 1
        val args = TrackingPhrases.splitArgs(km, split.paceSecPerKm, remainingNow)
        voice.request(
            GuidanceRequest(
                phraseKey = TrackingPhrases.SPLIT_KM,
                source = GuidanceSource.TRACKING,
                args = args,
                refreshArgs = { remaining()?.let { TrackingPhrases.splitArgs(km, split.paceSecPerKm, it) } ?: args },
            ),
        )
    }

    /**
     * 맞바람 구간 기록과 안내(FR-033~036, T078). 구간은 HEADWIND segment(진행 방위·맞바람 성분·안내 여부)로 남기고,
     * "지금은 맞바람이 불어요"는 3분 안에 반복하지 않는다. 목표 페이스·판정 범위는 바꾸지 않는다.
     */
    private fun onHeadwind(
        event: HeadwindDetector.Event,
        speak: Boolean = true,
    ) {
        when (event) {
            is HeadwindDetector.Event.Entered -> {
                val announced = event.announce && speak && !countdownQuiet()
                segments +=
                    TrackSegment(
                        nextSegmentSeq(),
                        TrackSegmentKind.HEADWIND,
                        event.startedAt,
                        null,
                        event.headingDegrees,
                        event.headwindMps,
                        announced,
                    )
                if (announced) requestHeadwind()
                emitAndDecide(RunEvent.HeadwindEntered)
            }

            is HeadwindDetector.Event.Announce -> {
                if (!speak || countdownQuiet()) return
                val index = segments.indexOfLast { it.kind == TrackSegmentKind.HEADWIND && it.endedAt == null }
                if (index >= 0) segments[index] = segments[index].copy(announced = true)
                requestHeadwind()
            }

            is HeadwindDetector.Event.Left -> {
                closeSegment(TrackSegmentKind.HEADWIND, event.at)
                emitAndDecide(RunEvent.HeadwindLeft)
            }
        }
    }

    /**
     * 신호 끊김·앱 공백 사이는 진행 방향을 잇지 않는다. 열린 HEADWIND 구간은 끊긴 시각 [at]에 닫아 끊긴 시간이 맞바람 구간에 들어가지 않게 한다.
     * 앱이 꺼졌다 이어 가면 복원한 열린 구간도 여기서 닫힌다.
     */
    private fun breakHeadwind(at: Instant) {
        headwind.reset()
        if (segments.none { it.kind == TrackSegmentKind.HEADWIND && it.endedAt == null }) return
        closeSegment(TrackSegmentKind.HEADWIND, at)
        emitAndDecide(RunEvent.HeadwindLeft)
    }

    private fun requestHeadwind() {
        voice.request(
            GuidanceRequest(
                TrackingPhrases.HEADWIND,
                GuidanceSource.TRACKING,
                priority = LOW_PRIORITY,
                expiresAfterMs = config.defaultCueExpiresMs,
            ),
        )
    }

    // 페이스 상태 확정과 안내는 같은 tick에서 낸다(contracts/run-session.md 보장).
    private fun coachPace(nowNanos: Long) {
        if (state != RunSessionState.RUNNING) return
        refreshPacePlayback()
        val out =
            paceCoach.update(
                nowNanos / NANOS_PER_MS,
                currentPace(),
                decision.targetPace,
                distanceMeters,
                decision.paceCues,
                goalCompletedAt != null,
                allowRequests = pacePlaybackAllowed,
            )
        out.newlyConfirmed?.let { emitAndDecide(RunEvent.PaceStateConfirmed(it)) }
        out.requests.forEach { request ->
            val queued =
                request.copy(
                    isStillValid = {
                        pacePlaybackAllowed && request.isStillValid?.invoke() != false
                    },
                )
            requestingPace = true
            try {
                paceRequests[voice.request(queued)] = request
                if (paceRequests.size > MAX_PENDING_PACE_RESULTS) paceRequests.remove(paceRequests.keys.first())
            } finally {
                requestingPace = false
            }
            val immediate = immediateGuidanceResults.toList()
            immediateGuidanceResults.clear()
            immediate.forEach(::onGuidanceResult)
        }
    }

    // ---------- 저장 ----------

    private fun interruptPace() {
        pacePlaybackAllowed = false
        paceCoach.interrupt()
    }

    private fun refreshPacePlayback() {
        pacePlaybackAllowed =
            state == RunSessionState.RUNNING && goalCompletedAt == null && !countdownQuiet() && currentPace() != null
    }

    /** 저장에 성공하면 true. */
    private suspend fun checkpoint(nowNanos: Long): Boolean {
        drain()
        // 저장은 suspend라 그 사이 같은 엔진 스레드에서 위치·걸음 입력이 더 쌓일 수 있다. 이번 patch에 넣은 곳까지만 저장됐다고 표시해야
        // 그 입력이 다음 저장에 들어간다. 저장 뒤 크기로 옮기면 그 점은 저장되지 않고, 복구 뒤 seq(목록 크기)가 저장된 seq와 겹친다.
        val pointsUpTo = routePoints.size
        val splitsUpTo = allSplits.size
        val cadenceUpTo = cadence.saveMark()
        val logsUpTo = unsavedLogs.size
        val patch =
            TrackingPatch(
                elapsedMs = elapsedMs,
                movingMs = movingMs,
                maxContinuousMovingMs = tracker.maxContinuousMovingMs,
                maxContinuousDistanceMeters = tracker.maxContinuousDistanceMeters,
                durationGoalAchieved = tracker.goalAchieved,
                distanceMeters = distanceMeters,
                averagePaceSecPerKm = averagePace(),
                stepCount = cadence.stepCount,
                routePoints = routePoints.subList(savedPoints, pointsUpTo).toList(),
                splits = allSplits.subList(savedSplits, splitsUpTo).toList(),
                cadenceSamples = cadence.unsavedSamples(cadenceUpTo),
                heartRateSamples = cadence.unsavedHeartRates(cadenceUpTo),
                pauses = pauses.toList(),
                voiceLogs = unsavedLogs.subList(0, logsUpTo).toList(),
                segments = segments.inStorageOrder(),
                goalCompletedAt = goalCompletedAt,
                cadenceValid = cadence.valid,
                trackingRuleVersion = config.version,
            )
        val record = sessionRecord(nowNanos)
        // 실패하면(예외 포함) 저장 지점을 옮기지 않아 다음 tick에 같은 내용을 다시 쓴다.
        if (guarded { store.checkpoint(record, patch) } !is DomainResult.Success) return false
        session = record
        savedPoints = pointsUpTo
        savedSplits = splitsUpTo
        cadence.markSaved(cadenceUpTo)
        unsavedLogs.subList(0, logsUpTo).clear()
        lastCheckpointNanos = nowNanos
        return true
    }

    private fun drain() {
        val logs = drainVoiceLogs()
        voiceLogs += logs
        unsavedLogs += logs
    }

    private fun sessionRecord(nowNanos: Long): RunSessionRecord =
        session.copy(
            state = state,
            pauseKind = pauseKind,
            pausedAt = pausedAt,
            lastCheckpointAt = wallAt(nowNanos),
            lastCheckpointElapsedNanos = nowNanos,
            bootCount = monotonic.bootCount(),
            elapsedMs = elapsedMs,
            movingMs = movingMs,
            distanceMeters = distanceMeters,
            currentContinuousMs = tracker.currentMs,
            currentContinuousDistanceMeters = tracker.currentDistanceMeters.takeIf { tracker.maxContinuousDistanceMeters != null },
            maxContinuousMovingMs = tracker.maxContinuousMovingMs,
            maxContinuousDistanceMeters = tracker.maxContinuousDistanceMeters,
            durationGoalAchieved = tracker.goalAchieved,
            goalCompletedAt = goalCompletedAt,
            nextSplitIndex = splits.nextIndex,
            stepCounterBase = cadence.stepCounterBase,
            cadenceSource = cadence.source,
            policyState = policy.encodeState(policyState),
            paceCoachState = paceCoach.encode(),
            ruleVersion = config.version,
            finishReason = finishReason,
        )

    // ---------- 화면·샘플 ----------

    private fun sampleAt(nowNanos: Long): RunSample {
        val reason = excludedReason()
        val pace = currentPace()
        return RunSample(
            at = wallAt(nowNanos),
            elapsedMs = elapsedMs,
            movingMs = movingMs,
            distanceMeters = distanceMeters,
            speedMps = emaSpeed.takeIf { pace != null },
            paceSecPerKm = pace,
            liveGap = if (reason == null) gapWindow.current(pace, altitudeSource) else null,
            cadenceSpm = cadence.currentSpm,
            cadenceSource = cadence.source,
            heartRateBpm = cadence.heartRates.lastOrNull()?.bpm,
            heartRateAt = cadence.heartRates.lastOrNull()?.at,
            heartRateTrusted = cadence.heartRates.lastOrNull()?.trusted ?: true,
            altitudeMeters = gapPoints.lastOrNull()?.altitudeMeters,
            excluded = reason != null,
            excludedReason = reason,
            policyTag = decision.policyTag,
            paceState = paceState(),
        )
    }

    private fun publish(sample: RunSample) {
        if (finished) return
        refreshPacePlayback()
        holder.publish(
            RunSessionSnapshot(
                runId = context.runId,
                kind = context.kind,
                mode = context.mode,
                state = state,
                pauseKind = pauseKind,
                stopped = motion.stopped,
                stoppedForMs = stoppedForMs(lastTickNanos),
                pausedForMs = pausedAt?.let { Duration.between(it, wallAt(lastTickNanos)).toMillis().coerceAtLeast(0) } ?: 0,
                signalLost = filter.signalLost,
                signalLostAtMovingMs = signalLostAtMovingMs?.takeIf { filter.signalLost },
                elapsedMs = elapsedMs,
                movingMs = movingMs,
                distanceMeters = distanceMeters,
                currentPaceSecPerKm = sample.paceSecPerKm,
                averagePaceSecPerKm = averagePace(),
                paceState = paceState(),
                targetPace = targetPace(),
                cadenceSpm = cadence.currentSpm,
                cadenceSource = cadence.source,
                heartRateBpm = cadence.currentHeartRate,
                remaining = remaining(),
                continuousGoalMs = tracker.continuousGoalMs,
                currentContinuousMs = tracker.currentContinuousMs,
                maxContinuousMs = tracker.maxContinuousMovingMs,
                goalDistanceMeters = targetDistance,
                journeyKind = context.start.journeyKind,
                currentContinuousDistanceMeters = tracker.currentDistanceMeters.takeIf { tracker.maxContinuousDistanceMeters != null },
                maxContinuousDistanceMeters = tracker.maxContinuousDistanceMeters,
                remainingDistanceMeters =
                    tracker.remainingDistanceMeters() ?: targetDistance?.let { (it - distanceMeters).coerceAtLeast(0.0) },
                restRemainingMs = restRemainingMs(sample.at),
                goalCompleted = goalCompletedAt != null,
                currentSplitIndex = splits.nextIndex,
                firstKilometer = distanceMeters < config.firstKilometerMeters,
                metronome = MetronomeView(session.metronome.enabled, session.metronome.targetSpm),
                policyView = decision.view,
                suggestFinish = decision.suggestFinish,
                cadenceUnavailable = cadence.unavailable,
                voiceUnavailable = voiceUnavailable(),
                watchStartFailed = watchStartFailed,
                watchDisconnected = cadence.watchDisconnected,
                watchStatus = cadence.watchStatus,
                finishSaveError = finishSaveError,
                coachingMuted = paceCoach.muted,
            ),
        )
    }

    // ---------- 지도 경로(017) ----------

    private fun addLivePoint(fix: LocationFix) {
        val weak = fix.accuracyMeters > config.maxAccuracyMeters
        val point =
            LiveRoutePoint(
                latitude = fix.latitude,
                longitude = fix.longitude,
                accuracyMeters = fix.accuracyMeters,
                atEpochMs = wallAt(fix.elapsedRealtimeNanos).toEpochMilli(),
                paceState = paceState(),
                policyTag = decision.policyTag,
                weak = weak,
            )
        // 진행 방향은 정확한 점이 기준점에서 충분히 멀어졌을 때만 바꾼다. 제자리 흔들림으로 부채꼴이 돌지 않게 한다.
        if (!weak) {
            val anchor = headingAnchor
            if (anchor == null) {
                headingAnchor = point
            } else if (Geo.distanceMeters(anchor.latitude, anchor.longitude, point.latitude, point.longitude) >= HEADING_MIN_METERS) {
                liveHeading = Geo.bearingDegrees(anchor.latitude, anchor.longitude, point.latitude, point.longitude)
                headingAnchor = point
            }
        }
        livePoints += point
    }

    private fun publishRoute() {
        if (finished) return
        val current = liveCurrent()
        publishedCurrent = current
        holder.publishRoute(
            LiveRoute(
                runId = context.runId,
                points = livePoints.toList(),
                gaps = liveGaps(),
                kilometers = liveKilometers.toList(),
                current = current,
            ),
        )
    }

    private fun liveCurrent(): LiveRouteCurrent {
        val last = livePoints.lastOrNull()
        val gps =
            when {
                last == null -> LiveGpsState.SEARCH
                filter.signalLost -> LiveGpsState.LOST
                last.weak -> LiveGpsState.WEAK
                else -> LiveGpsState.AVAILABLE
            }
        val moving = gps == LiveGpsState.AVAILABLE && state == RunSessionState.RUNNING && !motion.stopped
        return LiveRouteCurrent(last, liveHeading.takeIf { moving }, gps)
    }

    private fun liveGaps(): List<LiveRouteGap> =
        segments.mapNotNull { segment ->
            val kind =
                when (segment.kind) {
                    TrackSegmentKind.SIGNAL_LOST -> LiveRouteGapKind.SIGNAL_LOST
                    TrackSegmentKind.APP_GAP -> LiveRouteGapKind.APP_GAP
                    else -> return@mapNotNull null
                }
            LiveRouteGap(kind, segment.startedAt.toEpochMilli(), segment.endedAt?.toEpochMilli())
        }

    private fun excludedReason(): ExcludedReason? =
        when {
            pauseKind == PauseKind.MANUAL -> ExcludedReason.PAUSED_MANUAL
            motion.stopped -> ExcludedReason.STOPPED_EXCLUDED
            filter.signalLost -> ExcludedReason.SIGNAL_LOST
            else -> null
        }

    /** 지금 페이스. 멈춤·신호 불량·일시정지·거리 0이면 null. */
    private fun currentPace(): Double? {
        if (excludedReason() != null || distanceMeters <= 0) return null
        val speed = emaSpeed ?: return null
        if (speed <= config.stopSpeedKmh / 3.6) return null
        return 1_000 / speed
    }

    private fun averagePace(): Double? = averagePaceOf(distanceMeters, movingMs)

    private fun targetPace(): PaceRange? = decision.targetPace

    private fun paceState() = paceCoach.confirmed.takeIf { decision.targetPace != null }

    private fun remaining(): Remaining? {
        tracker.remainingMs()?.let { return Remaining.Time(it) }
        tracker.remainingDistanceMeters()?.let { return Remaining.Distance(it) }
        val target = targetDistance ?: return null
        return Remaining.Distance((target - distanceMeters).coerceAtLeast(0.0))
    }

    // ---------- 도구 ----------

    private fun updateEma(
        speed: Double,
        atNanos: Long,
    ) {
        val previous = emaSpeed
        val previousAt = lastEmaNanos
        lastEmaNanos = atNanos
        if (previous == null || previousAt == null) {
            emaSpeed = speed
            return
        }
        val dt = (atNanos - previousAt) / 1e9
        val alpha = 1 - exp(-dt / (config.paceEmaWindowMs / 1_000.0))
        emaSpeed = previous + alpha * (speed - previous)
    }

    private var lastEmaNanos: Long? = null

    // 기압계가 있으면 시작 GNSS 고도에 맞춘 기압 고도, 없으면 GNSS 5점 중앙값.
    private fun altitudeOf(fix: LocationFix): Double? {
        val baro = lastBaroAltitude
        val gnss = fix.altitudeMeters
        if (baro != null) {
            if (baroOffset == null && gnss != null) baroOffset = gnss - baro
            baroOffset?.let {
                altitudeSource = AltitudeSource.BAROMETER
                return baro + it
            }
        }
        if (gnss == null) return null
        altitudeSource = AltitudeSource.GNSS
        return smoother.add(gnss)
    }

    private fun openSegment(
        kind: TrackSegmentKind,
        at: Instant,
    ) {
        if (segments.any { it.kind == kind && it.endedAt == null }) return
        segments += TrackSegment(nextSegmentSeq(), kind, at, null, null, null, false)
    }

    private fun closeSegment(
        kind: TrackSegmentKind,
        at: Instant,
    ) {
        val index = segments.indexOfLast { it.kind == kind && it.endedAt == null }
        if (index < 0) return
        val open = segments[index]
        segments[index] = open.copy(endedAt = maxOf(at, open.startedAt))
    }

    private fun closeOpenPause(at: Instant) {
        val index = pauses.indexOfLast { it.endedAt == null }
        if (index >= 0) pauses[index] = pauses[index].copy(endedAt = maxOf(at, pauses[index].startedAt))
    }

    private fun nextSegmentSeq(): Int = (segments.maxOfOrNull { it.seq } ?: -1) + 1

    private fun emit(event: RunEvent) = holder.emit(event)

    private fun now(): Long = monotonic.elapsedRealtimeNanos()

    private fun wallAt(nanos: Long): Instant = baseWall.plusNanos(nanos - baseNanos)

    private companion object {
        // 정상적인 결과 지연을 추적할 최근 요청 수. 결과 유실로 러닝 내내 메모리가 늘지 않게 제한한다.
        const val MAX_PENDING_PACE_RESULTS = 16
        const val NANOS_PER_MS = 1_000_000L
        const val SECOND_MS = 1_000L
        const val FRESH_FIX_NANOS = 2_000_000_000L

        // 짧은 기록 지우기는 취소되지 않는 구간에서 돈다. 멈춰도 결과 화면으로 넘어가게 기다림에 상한을 둔다.
        const val DISCARD_TIMEOUT_MS = 10_000L

        // 맞바람·배터리 안내 우선순위(contracts/voice-guidance.md).
        const val LOW_PRIORITY = 4

        // 버티기 쉬는 시간 제한 안내(FR-044). 곧 러닝이 끝나므로 다른 006·008 안내보다 먼저 말한다.
        const val REST_PRIORITY = 0

        // 카운트다운 10초 + 001 한 발화 최대 3초.
        const val COUNTDOWN_QUIET_MS = 13_000L

        // 지도 진행 방향을 바꿀 최소 이동 거리(m). GPS 흔들림보다 크게 둔다.
        const val HEADING_MIN_METERS = 3.0
    }
}
