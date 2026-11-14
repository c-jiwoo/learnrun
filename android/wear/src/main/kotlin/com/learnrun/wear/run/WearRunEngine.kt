package com.learnrun.wear.run

import com.learnrun.core.data.watch.WearCheckpoint
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.CadenceSample
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.HeartRateSample
import com.learnrun.core.domain.model.run.HeartRateSource
import com.learnrun.core.domain.model.run.Pause
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.Split
import com.learnrun.core.domain.model.run.TrackSegment
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.tracking.CadenceDiagnostics
import com.learnrun.core.domain.tracking.CompletionEvaluator
import com.learnrun.core.domain.tracking.ContinuousMovingTracker
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.GuidanceResult
import com.learnrun.core.domain.tracking.GuidanceTicket
import com.learnrun.core.domain.tracking.HoldRestLimit
import com.learnrun.core.domain.tracking.LocationFilter
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.MotionDetector
import com.learnrun.core.domain.tracking.PaceCoach
import com.learnrun.core.domain.tracking.PaceCue
import com.learnrun.core.domain.tracking.PaceState
import com.learnrun.core.domain.tracking.RestRule
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.domain.tracking.SkipReason
import com.learnrun.core.domain.tracking.SplitCalculator
import com.learnrun.core.domain.tracking.TrackingPhrases
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.domain.watch.HeartRatePolicy
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import com.learnrun.wear.sensor.WearSensorSample
import java.time.Duration
import java.time.Instant

/** 페이스 상태가 바뀌거나(013 FR-024) 버티기에서 쉬는 시간 제한에 걸려(006 FR-044) 울릴 진동. */
enum class WearHaptic {
    FAST,
    IN_RANGE,

    // 버티기 쉬는 시간 제한: 쉬기 시작, 남은 5초부터 초마다, 자동 종료.
    REST_STARTED,
    REST_COUNTDOWN,
    REST_TIMED_OUT,
}

/** 워치 화면이 매초 받는 값(013 FR-024). */
data class WearRunSnapshot(
    val state: RunSessionState,
    val pauseKind: PauseKind?,
    val elapsedMs: Long,
    val movingMs: Long,
    val distanceMeters: Double,
    val currentPaceSecPerKm: Double?,
    val averagePaceSecPerKm: Double?,
    val heartRateBpm: Int?,
    val cadenceSpm: Double?,
    val paceState: PaceState?,
    val targetPace: PaceRange?,
    // 시간 축이면 남은 시간(ms), 거리 축이면 남은 거리(m). 달성 뒤 0, 목표가 없으면 null.
    val remainingMs: Long?,
    val remainingMeters: Double?,
    val goalCompleted: Boolean,
    val signalLost: Boolean,
    // 진행 링은 누적 이동 시간이 아니라 남은 연속 달리기 목표의 비율로 그린다.
    val targetDurationMs: Long? = null,
    val journeyKind: JourneyKind? = null,
    val currentContinuousDistanceMeters: Double? = null,
    val maxContinuousDistanceMeters: Double? = null,
    val targetDistanceMeters: Double? = null,
)

/**
 * 워치 단독 기록 엔진(013 US6, T039, research 11절). 006의 순수 규칙(위치 필터·구간·멈춤·연속 이동·완료·페이스 판정)을 그대로 쓰고,
 * 워치 화면과 저장에 필요한 orchestration만 둔다. 측정·음성·메트로놈·맞바람·달리는 중 피로 안내는 하지 않는다.
 *
 * - 시각은 워치 단조 시각(ns)으로 받고 벽시계는 시작 시각에 경과를 더해 만든다.
 * - 1초마다 [tick]을 부른다. 위치는 [onLocation], 심박·케이던스는 [onSample]로 넣는다.
 * - 멈춤 판정이 나면 시계는 그대로 두고 멈춤 구간을 판정 제외(STOPPED_EXCLUDED)로 남긴다. 일시정지는 사용자 명령으로만 한다.
 * - 멈춤·일시정지에서 연속 구간을 끊을지는 006과 같은 여정별 규칙을 쓴다. 버티기는 30초 쉬면 [TickResult.finish]로 끝내라고 알린다(006 FR-038·FR-044).
 * - 페이스 판정은 [PaceCoach]가 하고, 빠름·범위 안 확정 요청을 진동으로 바꾼다. 같은 진동은 60초 안에 반복하지 않는다(FR-024).
 * - [checkpoint]로 10초마다 저장할 상태를 내고, [restore]된 엔진은 마지막 중간 저장 지점부터 이어 간다(US6-6).
 */
class WearRunEngine(
    private val prep: WatchPrepEnvelope,
    val startedAt: Instant,
    startNanos: Long,
    private val config: TrackingRuleConfig = TrackingRuleConfig.DEFAULT,
    restored: Restored? = null,
    private val cadenceDiagnostics: CadenceDiagnostics = CadenceDiagnostics(),
) {
    /** 이어 달리기 입력. [checkpoint] 시각부터 [resumeNanos]까지는 앱 공백이라 이동 시간에 넣지 않는다. */
    data class Restored(
        val tracking: Tracking,
        val checkpoint: WearCheckpoint,
        val resumeNanos: Long,
    )

    data class TickResult(
        val haptic: WearHaptic?,
        val goalReached: Boolean,
        // 버티기 쉬는 시간 제한 진동. 페이스 진동과 같은 초에 겹치면 이쪽을 먼저 울린다.
        val restHaptic: WearHaptic? = null,
        // 쉬는 시간 제한이 지나 이 사유로 끝내야 하면 non-null이다. 한 번만 나온다.
        val finish: FinishReason? = null,
    )

    private val kind: RunKind = prep.request.start.kind
    private val goalSnapshot: GoalSnapshot = prep.snapshot.preparedGoalSnapshot ?: requireNotNull(prep.request.start.goalSnapshot)
    private val targetPace: PaceRange? = prep.snapshot.targetPace
    private val journeyKind = prep.snapshot.journeyKind
    private val targetDistanceInput: Double? = prep.snapshot.targetDistanceMeters
    private val targetDistance: Double? = CompletionEvaluator.targetDistance(kind, goalSnapshot, targetDistanceInput, journeyKind)

    private val filter = LocationFilter(config)
    private val motion = MotionDetector(config)
    private val splits = SplitCalculator()
    private val tracker = ContinuousMovingTracker.forRun(kind, goalSnapshot, journeyKind, targetDistanceInput)
    private val coach = PaceCoach(config)

    // 버티기 쉬는 시간 제한(006 FR-044). 쉬기 시작한 때는 멈춤이 시작된 때와 일시정지한 때 중 먼저다.
    private val restLimit = HoldRestLimit.forRun(tracker, config)
    private var restSinceNanos: Long? = null

    // 벽시계 = baseWall + (nanos - baseNanos). 이어 달리면 재개 시각으로 다시 잡는다.
    private var baseWall: Instant = startedAt
    private var baseNanos: Long = startNanos
    private var lastTickNanos: Long = startNanos

    var state: RunSessionState = RunSessionState.RUNNING
        private set
    var pauseKind: PauseKind? = null
        private set
    private var elapsedMs = 0L
    private var movingMs = 0L
    private var distanceMeters = 0.0
    private var goalCompletedAt: Instant? = null
    private var goalAnnouncementPending = false
    private val pendingDistances = ArrayDeque<Pair<Long, Double>>()
    private var firstSlowDistanceNanos: Long? = null

    private val routePoints = mutableListOf<RoutePoint>()
    private val doneSplits = mutableListOf<Split>()
    private val pauses = mutableListOf<Pause>()
    private val segments = mutableListOf<TrackSegment>()
    private val heartRates = mutableListOf<HeartRateSample>()
    private val cadences = mutableListOf<CadenceSample>()

    private var latestSpeed: Pair<Long, Double>? = null
    private var latestHeartRate: WearSensorSample? = null
    private var latestCadence: WearSensorSample? = null
    private var lastHeartRateNanos: Long? = null
    private var nextCadenceNanos: Long? = null
    private var lastMotionStopped = false
    private val recentDistances = ArrayDeque<Pair<Long, Double>>()

    init {
        if (restored != null) restore(restored) else filter.begin(startNanos)
    }

    val snapshot: WearRunSnapshot
        get() {
            val now = lastTickNanos
            val heartRate = latestHeartRate?.takeIf { now - it.elapsedRealtimeNanos in 0..config.heartRateRecentMs * NANOS_PER_MS }
            val cadence = latestCadence?.takeIf { now - it.elapsedRealtimeNanos in 0..config.heartRateRecentMs * NANOS_PER_MS }
            return WearRunSnapshot(
                state = state,
                pauseKind = pauseKind,
                elapsedMs = elapsedMs,
                movingMs = movingMs,
                distanceMeters = distanceMeters,
                currentPaceSecPerKm = currentPace(now),
                averagePaceSecPerKm = if (distanceMeters > 0 && movingMs > 0) movingMs / distanceMeters else null,
                heartRateBpm = heartRate?.heartRateBpm,
                cadenceSpm = cadence?.cadenceSpm,
                paceState = coach.confirmed,
                targetPace = targetPace,
                remainingMs = tracker.remainingMs(),
                remainingMeters = tracker.remainingDistanceMeters() ?: targetDistance?.let { (it - distanceMeters).coerceAtLeast(0.0) },
                goalCompleted = goalCompletedAt != null,
                signalLost = filter.signalLost,
                targetDurationMs = tracker.continuousGoalMs,
                journeyKind = journeyKind,
                currentContinuousDistanceMeters = tracker.currentDistanceMeters.takeIf { tracker.distanceEnabled },
                maxContinuousDistanceMeters = tracker.maxContinuousDistanceMeters,
                targetDistanceMeters = targetDistance,
            )
        }

    fun onLocation(fix: LocationFix) {
        // 일시정지 동안은 위치를 쓰지 않는다.
        if (state == RunSessionState.PAUSED) return
        if (state != RunSessionState.RUNNING) return
        val outcome = filter.accept(fix, stopped = motion.stopped)
        outcome.event?.let { onSignalEvent(it) }
        if (outcome.store) {
            config.motionSpeedMps(fix)?.let { latestSpeed = fix.elapsedRealtimeNanos to it }
            routePoints +=
                RoutePoint(
                    routePoints.size,
                    wallAt(fix.elapsedRealtimeNanos),
                    fix.latitude,
                    fix.longitude,
                    fix.altitudeMeters,
                    fix.accuracyMeters,
                )
        }
        if (outcome.counted && outcome.distanceMeters > 0 && !motion.stopped) {
            distanceMeters += outcome.distanceMeters
            recentDistances.addLast(fix.elapsedRealtimeNanos to distanceMeters)
            doneSplits += splits.add(distanceMeters, movingMs)
            if (tracker.distanceEnabled) pendingDistances.addLast(fix.elapsedRealtimeNanos to outcome.distanceMeters)
            checkDistanceGoal(fix.elapsedRealtimeNanos)
        }
    }

    /** Health Services SPEED 값. 위치에 속도가 실려 오면 따로 부르지 않아도 된다. */
    fun onSpeed(
        nanos: Long,
        metersPerSecond: Double,
    ) {
        latestSpeed = nanos to metersPerSecond
    }

    fun onSample(
        sample: WearSensorSample,
        receivedNanos: Long = lastTickNanos,
    ) {
        val nanos = sample.elapsedRealtimeNanos
        if (sample.cadenceSpm != null) cadenceDiagnostics.received("watch_engine", receivedNanos, nanos)
        // Health Services는 심박과 케이던스를 별도 이벤트로 보낸다.
        if ((sample.heartRateBpm ?: 0) > 0 && (latestHeartRate == null || nanos > latestHeartRate!!.elapsedRealtimeNanos)) {
            latestHeartRate = sample.copy(trusted = HeartRatePolicy.isTrusted(sample.heartRateBpm, sample.trusted))
        }
        if (sample.cadenceSpm != null && (latestCadence == null || nanos > latestCadence!!.elapsedRealtimeNanos)) latestCadence = sample
    }

    /** 1초마다 부른다. */
    fun tick(nowNanos: Long): TickResult {
        advance(nowNanos)
        cadenceDiagnostics.decision(nowNanos, latestCadence?.elapsedRealtimeNanos, config.heartRateRecentMs)
        val haptic = coachTick(nowNanos)
        val reached = goalAnnouncementPending
        goalAnnouncementPending = false
        val rest = restLimit.update(restedMs(nowNanos))
        val restHaptic =
            when (rest) {
                HoldRestLimit.Alert.Started -> WearHaptic.REST_STARTED
                is HoldRestLimit.Alert.Countdown -> WearHaptic.REST_COUNTDOWN
                HoldRestLimit.Alert.TimedOut -> WearHaptic.REST_TIMED_OUT
                null -> null
            }
        val finish =
            if (rest == HoldRestLimit.Alert.TimedOut) {
                if (state == RunSessionState.PAUSED) FinishReason.PAUSE_TIMEOUT else FinishReason.STOP
            } else {
                null
            }
        return TickResult(haptic, reached, restHaptic, finish)
    }

    /** 버티기에서 멈춤·일시정지로 쉰 시간. 다시 움직이기 시작했으면 재개로 확정될 때까지 더 세지 않는다(006 FR-044). */
    private fun restedMs(nowNanos: Long): Long? {
        if (!restLimit.enabled || goalCompletedAt != null) return null
        val resting = state == RunSessionState.PAUSED || (state == RunSessionState.RUNNING && motion.stopped)
        if (!resting) return null
        val since = restSinceNanos ?: return null
        val resumingAt = motion.pendingResumeSinceMs?.takeIf { state == RunSessionState.RUNNING }?.let { it * NANOS_PER_MS }
        val until = if (resumingAt != null && resumingAt < nowNanos) resumingAt else nowNanos
        return ((until - since) / NANOS_PER_MS).coerceAtLeast(0)
    }

    /** 버티기에서 쉬는 동안 자동 종료까지 남은 시간. 쉬고 있지 않으면 null. */
    fun restRemainingMs(nowNanos: Long): Long? = restLimit.remainingMs(restedMs(nowNanos))

    /** 명령 직전의 거리·시간도 확정하되 알림은 외부 tick이 한 번만 가져간다. */
    private fun advance(nowNanos: Long) {
        val previousTickNanos = lastTickNanos
        val dt = ((nowNanos - lastTickNanos) / NANOS_PER_MS).coerceAtLeast(0)
        lastTickNanos = nowNanos
        if (state == RunSessionState.RUNNING) {
            elapsedMs += dt
            movingMs += dt
            filter.tick(nowNanos)?.let { onSignalEvent(it) }
            // 신호 불량 동안은 멈춤·재개를 새로 판정하지 않는다(휴대폰과 같다, S15P31E104-602).
            val speed = latestSpeed?.takeIf { !filter.signalLost && nowNanos - it.first <= SPEED_FRESH_NANOS }?.second
            val result = motion.update(nowNanos / NANOS_PER_MS, speed, null)
            when (val transition = result.transition) {
                is MotionDetector.Transition.Stopped -> onStopped(transition.startedAtMs, nowNanos, previousTickNanos)
                is MotionDetector.Transition.Resumed -> onMoving(transition.resumedAtMs * NANOS_PER_MS, previousTickNanos)
                null -> Unit
            }
            confirmContinuousDistance(nowNanos, speed)
            if (!motion.stopped && tracker.add(dt)) reachGoal(nowNanos)
        } else if (state == RunSessionState.PAUSED) {
            elapsedMs += dt
        }
        recordSensors(nowNanos)
    }

    /** 사용자가 직접 멈춘다. */
    fun pause(nowNanos: Long) {
        if (state != RunSessionState.RUNNING) return
        advance(nowNanos)
        openPause(nowNanos)
    }

    fun resume(nowNanos: Long) {
        if (state != RunSessionState.PAUSED) return
        advance(nowNanos)
        resumeInternal(nowNanos)
    }

    /** 끝낸다. 열린 일시정지·구간을 닫고 잔여 구간·평균 페이스·완료 여부를 채운다. */
    fun finish(
        nowNanos: Long,
        reason: FinishReason,
    ): Tracking {
        // 마지막 fix 직후의 종료도 tick과 같은 이동 확인·목표 판정을 거친다.
        advance(nowNanos)
        state = RunSessionState.FINISHING
        val endedAt = wallAt(nowNanos)
        return finalize(current(), endedAt, reason)
    }

    /** 지금까지의 tracking. 중간 저장과 요약에 쓴다. */
    fun current(): Tracking =
        Tracking.empty().copy(
            elapsedMs = elapsedMs,
            movingMs = movingMs,
            maxContinuousMovingMs = tracker.maxContinuousMovingMs,
            maxContinuousDistanceMeters = tracker.maxContinuousDistanceMeters,
            durationGoalAchieved = tracker.goalAchieved,
            distanceMeters = distanceMeters,
            averagePaceSecPerKm = if (distanceMeters > 0 && movingMs > 0) movingMs / distanceMeters else null,
            routePoints = routePoints.toList(),
            splits = doneSplits.toList(),
            cadenceSamples = cadences.toList(),
            heartRateSamples = heartRates.toList(),
            pauses = pauses.toList(),
            weather = prep.request.start.weather,
            segments = segments.toList(),
            goalCompletedAt = goalCompletedAt,
            trackingRuleVersion = config.version,
        )

    fun checkpoint(nowNanos: Long): WearCheckpoint =
        WearCheckpoint(
            at = wallAt(nowNanos),
            elapsedMs = elapsedMs,
            movingMs = movingMs,
            distanceMeters = distanceMeters,
            nextSplitIndex = splits.nextIndex,
            splitStartMovingMs = splits.splitStartMovingMs,
            currentContinuousMs = tracker.currentMs,
            maxContinuousMovingMs = tracker.maxContinuousMovingMs,
            durationGoalAchieved = tracker.goalAchieved,
            goalCompletedAt = goalCompletedAt,
            pauseKind = pauseKind.takeIf { state == RunSessionState.PAUSED },
            paceCoachState = coach.encode(),
            currentContinuousDistanceMeters = tracker.currentDistanceMeters.takeIf { tracker.distanceEnabled },
            maxContinuousDistanceMeters = tracker.maxContinuousDistanceMeters,
        )

    private fun restore(restored: Restored) {
        val tracking = restored.tracking
        val checkpoint = restored.checkpoint
        elapsedMs = checkpoint.elapsedMs
        movingMs = checkpoint.movingMs
        distanceMeters = checkpoint.distanceMeters
        goalCompletedAt = checkpoint.goalCompletedAt
        routePoints += tracking.routePoints
        doneSplits += tracking.splits
        pauses += tracking.pauses.filter { it.endedAt != null }
        heartRates += tracking.heartRateSamples.orEmpty()
        cadences += tracking.cadenceSamples
        segments += tracking.segments.filter { it.endedAt != null }
        splits.restore(checkpoint.nextSplitIndex, checkpoint.splitStartMovingMs, checkpoint.distanceMeters, checkpoint.movingMs)
        tracker.restore(checkpoint.currentContinuousMs, checkpoint.maxContinuousMovingMs, checkpoint.durationGoalAchieved)
        tracker.restoreDistance(
            checkpoint.currentContinuousDistanceMeters,
            checkpoint.maxContinuousDistanceMeters ?: tracking.maxContinuousDistanceMeters,
        )
        coach.restore(checkpoint.paceCoachState)
        // 중간 저장 뒤 앱이 꺼져 있던 시간은 공백 구간으로 남기고 이동 시간에 넣지 않는다. 연속 이동 구간도 끝낸다.
        // 재개 시각은 [markResumedAt]으로 받는다. 그때까지는 중간 저장 시각을 기준으로 둔다.
        baseWall = checkpoint.at
        baseNanos = restored.resumeNanos
        lastTickNanos = restored.resumeNanos
        filter.begin(restored.resumeNanos)
        motion.reset()
        state = RunSessionState.RUNNING
        pauseKind = null
    }

    /** 이어 달리기에서 재개 시각의 벽시계를 넘긴다. 중간 저장 뒤 꺼져 있던 시간은 공백 구간으로 남기고 연속 이동 구간을 끊는다. */
    fun markResumedAt(wallNow: Instant) {
        val checkpointAt = baseWall
        baseWall = wallNow
        val gapMs = Duration.between(checkpointAt, wallNow).toMillis()
        if (gapMs <= 0) return
        segments += TrackSegment(segments.size, TrackSegmentKind.APP_GAP, checkpointAt, wallNow, null, null, announced = false)
        tracker.onAppGap(gapMs, assessment = false, limitMs = config.assessmentGapLimitMs, restLimitMs = config.holdRestLimitMs)
    }

    private fun onSignalEvent(event: LocationFilter.SignalEvent) {
        when (event) {
            is LocationFilter.SignalEvent.Lost -> openSegment(TrackSegmentKind.SIGNAL_LOST, wallAt(event.sinceNanos))
            is LocationFilter.SignalEvent.Recovered -> closeSegment(TrackSegmentKind.SIGNAL_LOST, wallAt(event.atNanos))
        }
    }

    private fun onStopped(
        startedAtMs: Long,
        nowNanos: Long,
        previousTickNanos: Long,
    ) {
        // 느려지기 시작한 때부터 더한 이동 시간은 되돌린다. 시계는 멈추지 않고 STOPPED_EXCLUDED 구간만 연다(006 FR-031).
        val overcount = (nowNanos / NANOS_PER_MS - startedAtMs).coerceAtLeast(0)
        movingMs = (movingMs - overcount).coerceAtLeast(0)
        // 연속 시간에는 이번 tick을 아직 더하지 않았다. 구간을 끊지 않는 여정은 지난 tick까지 더한 만큼만 되돌린다(006 FR-038).
        val counted = (previousTickNanos / NANOS_PER_MS - startedAtMs).coerceAtLeast(0)
        tracker.retract(if (tracker.restRule == RestRule.BREAK) overcount else counted)
        commitDistancesBefore(startedAtMs * NANOS_PER_MS)
        tracker.onRest()
        clearPendingDistances()
        if (restSinceNanos == null) restSinceNanos = startedAtMs * NANOS_PER_MS
        lastMotionStopped = true
        openSegment(TrackSegmentKind.STOPPED_EXCLUDED, wallAt(startedAtMs * NANOS_PER_MS))
    }

    private fun onMoving(
        nowNanos: Long,
        previousTickNanos: Long,
    ) {
        discardDistancesBefore(nowNanos)
        lastMotionStopped = false
        restSinceNanos = null
        closeSegment(TrackSegmentKind.STOPPED_EXCLUDED, wallAt(nowNanos))
        // 이어 세는 여정은 재개로 확정되기까지 달린 시간도 이어 달린 시간에 넣는다(006 FR-038).
        if (tracker.restRule != RestRule.BREAK && tracker.add(((previousTickNanos - nowNanos) / NANOS_PER_MS).coerceAtLeast(0))) {
            reachGoal(previousTickNanos)
        }
    }

    private fun openPause(atNanos: Long) {
        state = RunSessionState.PAUSED
        pauseKind = PauseKind.MANUAL
        pauses += Pause(wallAt(atNanos), null, PauseKind.MANUAL)
        // 멈춘 채 일시정지하면 멈춤 구간은 여기서 끝낸다. 재개는 멈춤 판정을 지우기만 해서 닫히지 않는다(S15P31E104-569, 휴대폰과 같다).
        closeSegment(TrackSegmentKind.STOPPED_EXCLUDED, wallAt(atNanos))
        tracker.onRest()
        clearPendingDistances()
        if (restSinceNanos == null) restSinceNanos = atNanos
        recentDistances.clear()
    }

    private fun closeOpenPause(nowNanos: Long) {
        val index = pauses.indexOfLast { it.endedAt == null }
        if (index >= 0) pauses[index] = pauses[index].copy(endedAt = maxOf(wallAt(nowNanos), pauses[index].startedAt))
    }

    private fun resumeInternal(nowNanos: Long) {
        closeOpenPause(nowNanos)
        state = RunSessionState.RUNNING
        pauseKind = null
        restSinceNanos = null
        motion.reset()
        lastMotionStopped = false
        filter.begin(nowNanos)
    }

    private fun checkDistanceGoal(nowNanos: Long) {
        if (journeyKind == JourneyKind.EXTEND || tracker.distanceEnabled) return
        if (targetDistance?.let { distanceMeters >= it } == true) reachGoal(nowNanos)
    }

    private fun reachGoal(nowNanos: Long) {
        if (goalCompletedAt != null) return
        goalCompletedAt = wallAt(nowNanos)
        goalAnnouncementPending = true
    }

    private fun clearPendingDistances() {
        pendingDistances.clear()
        firstSlowDistanceNanos = null
    }

    private fun discardDistancesBefore(atNanos: Long) {
        while (pendingDistances.firstOrNull()?.let { it.first < atNanos } == true) pendingDistances.removeFirst()
    }

    private fun commitDistancesBefore(exclusiveNanos: Long? = null) {
        while (pendingDistances.firstOrNull()?.let { exclusiveNanos == null || it.first < exclusiveNanos } == true) {
            val (at, meters) = pendingDistances.removeFirst()
            if (tracker.addDistance(meters)) reachGoal(at)
        }
    }

    /** 006과 같은 보류 정책. 멈춤 후보의 GPS 잡음으로 완료·최장값을 먼저 확정하지 않는다. */
    private fun confirmContinuousDistance(
        nowNanos: Long,
        speedMps: Double?,
    ) {
        if (!tracker.distanceEnabled) return
        if (speedMps == null) {
            discardDistancesBefore(nowNanos - config.stopHoldMs * NANOS_PER_MS + 1)
            if (pendingDistances.isEmpty()) firstSlowDistanceNanos = null
            return
        }
        if (motion.stopped) {
            firstSlowDistanceNanos = null
            val resumeSince = motion.pendingResumeSinceMs
            if (resumeSince == null) pendingDistances.clear() else discardDistancesBefore(resumeSince * NANOS_PER_MS)
            return
        }
        motion.pendingStopSinceMs?.let {
            commitDistancesBefore(it * NANOS_PER_MS)
            return
        }
        firstSlowDistanceNanos =
            if (speedMps < config.stopSpeedKmh / 3.6) firstSlowDistanceNanos ?: latestSpeed?.first ?: nowNanos else null
        commitDistancesBefore(firstSlowDistanceNanos)
    }

    private fun recordSensors(nowNanos: Long) {
        recordHeartRates(nowNanos)
        val sample = latestCadence ?: return
        val next = nextCadenceNanos ?: (nowNanos + config.cadenceIntervalMs * NANOS_PER_MS).also { nextCadenceNanos = it }
        if (nowNanos < next) return
        nextCadenceNanos = next + config.cadenceIntervalMs * NANOS_PER_MS
        val excluded = state != RunSessionState.RUNNING || motion.stopped || filter.signalLost
        val spm = sample.takeIf { nowNanos - it.elapsedRealtimeNanos in 0..config.heartRateRecentMs * NANOS_PER_MS }?.cadenceSpm
        if (!excluded && spm != null) cadences += CadenceSample(cadences.size, wallAt(nowNanos), spm, CadenceSource.WATCH)
    }

    // 기록은 새로 받은 심박일 때만 남긴다.
    private fun recordHeartRates(nowNanos: Long) {
        val received = latestHeartRate?.takeIf { nowNanos - it.elapsedRealtimeNanos in 0..SAMPLE_ACCEPT_NANOS } ?: return
        if (received.elapsedRealtimeNanos == lastHeartRateNanos) return
        heartRates +=
            HeartRateSample(
                heartRates.size,
                wallAt(received.elapsedRealtimeNanos),
                checkNotNull(received.heartRateBpm),
                received.trusted,
                HeartRateSource.WATCH_LIVE,
            )
        lastHeartRateNanos = received.elapsedRealtimeNanos
    }

    private fun coachTick(nowNanos: Long): WearHaptic? {
        val pace = if (state == RunSessionState.RUNNING && !motion.stopped && !filter.signalLost) currentPace(nowNanos) else null
        val output = coach.update(nowNanos / NANOS_PER_MS, pace, targetPace, distanceMeters, CUES, goalCompletedAt != null)
        return output.requests.firstNotNullOfOrNull { request ->
            val haptic =
                when (request.phraseKey) {
                    TrackingPhrases.FAST, TrackingPhrases.FIRST_KM -> WearHaptic.FAST
                    TrackingPhrases.IN_RANGE -> WearHaptic.IN_RANGE
                    else -> null
                }
            // 워치 단독은 TTS 대신 진동을 선택한 시각을 같은 코칭 반복 기준에 반영한다.
            if (haptic != null) {
                coach.onStarted(request, nowNanos / NANOS_PER_MS)
            } else {
                coach.onGuidanceResult(
                    request,
                    GuidanceResult.Skipped(
                        GuidanceTicket(0),
                        SkipReason.UNKNOWN_PHRASE,
                    ),
                    nowNanos / NANOS_PER_MS,
                )
            }
            haptic
        }
    }

    // 최근 10초 동안 늘어난 거리로 지금 페이스를 낸다. 거리가 5m도 안 늘었으면 모른다.
    private fun currentPace(nowNanos: Long): Double? {
        while (recentDistances.isNotEmpty() && nowNanos - recentDistances.first().first > PACE_WINDOW_NANOS) recentDistances.removeFirst()
        val first = recentDistances.firstOrNull() ?: return null
        val last = recentDistances.last()
        val meters = last.second - first.second
        val seconds = (last.first - first.first) / NANOS_PER_SECOND
        if (meters < MIN_PACE_METERS || seconds <= 0) return null
        return seconds / meters * 1_000
    }

    private fun openSegment(
        kind: TrackSegmentKind,
        at: Instant,
    ) {
        if (segments.any { it.kind == kind && it.endedAt == null }) return
        segments += TrackSegment(segments.size, kind, at, null, null, null, announced = false)
    }

    private fun closeSegment(
        kind: TrackSegmentKind,
        at: Instant,
    ) {
        val index = segments.indexOfLast { it.kind == kind && it.endedAt == null }
        if (index >= 0) segments[index] = segments[index].copy(endedAt = maxOf(at, segments[index].startedAt))
    }

    private fun finalize(
        base: Tracking,
        endedAt: Instant,
        reason: FinishReason,
    ): Tracking {
        val closedPauses = base.pauses.map { if (it.endedAt == null) it.copy(endedAt = maxOf(endedAt, it.startedAt)) else it }
        val closedSegments = base.segments.map { if (it.endedAt == null) it.copy(endedAt = maxOf(endedAt, it.startedAt)) else it }
        val rest = splits.finish(base.distanceMeters, base.movingMs)
        return base.copy(
            endedAt = endedAt,
            elapsedMs = Duration.between(startedAt, endedAt).toMillis().coerceAtLeast(base.movingMs),
            splits = base.splits + listOfNotNull(rest),
            pauses = closedPauses,
            segments = closedSegments,
            trackingEndReason = reason.toEndReason(),
            completed =
                CompletionEvaluator.evaluate(
                    kind,
                    goalSnapshot,
                    targetDistanceInput,
                    base.durationGoalAchieved,
                    base.distanceMeters,
                    journeyKind,
                    base.maxContinuousDistanceMeters,
                ),
        )
    }

    private fun wallAt(nanos: Long): Instant = baseWall.plusNanos(nanos - baseNanos)

    /** 시간 축인지. 화면이 남은 시간·남은 거리 중 무엇을 보일지 정한다. */
    val durationAxis: Boolean get() = tracker.enabled

    /** 워치가 심박을 믿을 수 없다고 표시한 값도 그대로 둔다(FR-013). */
    private companion object {
        const val NANOS_PER_MS = 1_000_000L
        const val NANOS_PER_SECOND = 1_000_000_000.0
        const val SPEED_FRESH_NANOS = 2_000_000_000L
        const val SAMPLE_ACCEPT_NANOS = 30_000_000_000L
        const val PACE_WINDOW_NANOS = 10_000_000_000L
        const val MIN_PACE_METERS = 5.0
        val CUES: Set<PaceCue> = setOf(PaceCue.FIRST_KM, PaceCue.FAST, PaceCue.IN_RANGE)

        @Suppress("unused")
        val UNUSED = HeartRatePolicy
    }
}
