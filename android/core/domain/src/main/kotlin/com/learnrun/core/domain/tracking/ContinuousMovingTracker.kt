package com.learnrun.core.domain.tracking

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.JourneyKind

/** 멈춤(판정 제외)·일시정지에서 연속 구간을 다루는 방식(FR-038, 2026-11-12). */
enum class RestRule {
    /** 여정 종류가 없는 이전 시작 조건. 멈춤·일시정지마다 지금 구간을 끝낸다. */
    BREAK,

    /** 늘리기. 연속 조건이 없어 끊지 않고 이동 시간을 이어 센다. */
    CONTINUE,

    /** 버티기. 끊지 않고 이어 세되 [HoldRestLimit]이 지나면 엔진이 러닝을 끝낸다(FR-044). */
    LIMITED,
}

/**
 * 여정별 최대 연속 이동(FR-038). 시간 고정은 시간, 거리 버티기는 거리를 센다.
 * 일시정지·멈춤(판정 제외)·앱 공백에서 지금 구간을 끝낼지는 [restRule]이 정한다(2026-11-12). 신호 불량은 사용자가 멈춘 게 아니므로 끊지 않는다.
 * 측정의 20초 이하 앱 공백은 끊지 않고 이어 세되 공백 시간은 더하지 않는다(부르는 쪽이 [add]하지 않으면 된다).
 * 목표 시간을 한 번 채우면 [goalAchieved]는 그 뒤 휴식으로 되돌아가지 않는다.
 */
class ContinuousMovingTracker(
    // 시간 고정 스테이지 러닝만 true. 거리 버티기는 distanceGoalMeters로 따로 센다.
    val enabled: Boolean,
    private val goalMs: Long?,
    private val distanceGoalMeters: Double? = null,
    val restRule: RestRule = RestRule.BREAK,
) {
    var currentDistanceMeters: Double = 0.0
        private set
    private var maxDistance = 0.0
    private var distanceAchieved = false
    val distanceEnabled: Boolean get() = distanceGoalMeters != null
    val maxContinuousDistanceMeters: Double? get() = distanceGoalMeters?.let { maxDistance }

    /** 거리 버티기의 한 번에 이어 달려야 하는 거리. 거리 버티기가 아니면 null. */
    val continuousDistanceGoalMeters: Double? get() = distanceGoalMeters

    /** 거리 버티기에 채택된 이동 거리만 더한다. 걷기도 연속 이동이다. */
    fun addDistance(meters: Double): Boolean {
        if (distanceGoalMeters == null || !meters.isFinite() || meters <= 0) return false
        currentDistanceMeters += meters
        maxDistance = maxOf(maxDistance, currentDistanceMeters)
        if (!distanceAchieved && currentDistanceMeters >= distanceGoalMeters) {
            distanceAchieved = true
            return true
        }
        return false
    }

    fun remainingDistanceMeters(): Double? =
        distanceGoalMeters?.let {
            if (distanceAchieved) 0.0 else (it - currentDistanceMeters).coerceAtLeast(0.0)
        }

    fun restoreDistance(
        current: Double?,
        max: Double?,
    ) {
        currentDistanceMeters = current ?: 0.0
        maxDistance = maxOf(max ?: 0.0, currentDistanceMeters)
        distanceAchieved = distanceGoalMeters?.let { maxDistance >= it } == true
    }

    var currentMs: Long = 0
        private set
    private var maxMs = 0L

    // 지금 구간 전까지의 최대. [retract]가 지금 구간을 줄일 때 최대를 되돌리는 기준이다.
    private var maxBeforeSegment = 0L

    private var achieved = false

    val maxContinuousMovingMs: Long? get() = if (enabled) maxMs else null
    val goalAchieved: Boolean? get() = if (enabled) achieved else null

    /** 한 번에 이어 달려야 하는 목표 시간. 시간 축이 아니면 null. 달리기 화면 연속 구간 카드가 쓴다. */
    val continuousGoalMs: Long? get() = if (enabled) goalMs else null

    /** 지금 연속 구간 이동 시간. 시간 축이 아니면 null. */
    val currentContinuousMs: Long? get() = if (enabled) currentMs else null

    /** 이동 시간을 [ms]만큼 더한다. 이번에 처음 목표를 채웠으면 true. */
    fun add(ms: Long): Boolean {
        if (!enabled || ms <= 0) return false
        currentMs += ms
        if (currentMs > maxMs) maxMs = currentMs
        if (!achieved && goalMs != null && currentMs >= goalMs) {
            achieved = true
            return true
        }
        return false
    }

    /**
     * 지금 구간에서 [ms]를 거슬러 뺀다. 멈춤 판정 동안 더한 이동 시간을 되돌릴 때 연속 구간에서도 같이 뺀다(FR-038).
     * 이미 채운 목표([goalAchieved])는 되돌리지 않는다.
     */
    fun retract(ms: Long) {
        if (!enabled || ms <= 0) return
        currentMs = (currentMs - ms).coerceAtLeast(0)
        maxMs = maxOf(maxBeforeSegment, currentMs)
    }

    /** 멈춤(판정 제외)·일시정지가 시작됐다. 여정 종류가 없는 이전 시작 조건만 지금 구간을 끝낸다(FR-038). */
    fun onRest() {
        if (restRule == RestRule.BREAK) breakSegment()
    }

    /** 지금 구간을 끝낸다. 다음 이동부터 새 구간을 센다. */
    fun breakSegment() {
        currentMs = 0
        currentDistanceMeters = 0.0
        maxBeforeSegment = maxMs
    }

    /**
     * 앱 공백(APP_GAP) 처리(research 8·13절). 측정에서 [limitMs] 이하 공백은 끊지 않고 공백 시간도 더하지 않는다.
     * 늘리기는 끊지 않고, 버티기는 [restLimitMs] 이하 공백만 이어 센다(FR-038). 그 밖에는 지금 구간을 끝낸다.
     */
    fun onAppGap(
        gapMs: Long,
        assessment: Boolean,
        limitMs: Long,
        restLimitMs: Long = 0,
    ) {
        if (assessment && gapMs <= limitMs) return
        if (restRule == RestRule.CONTINUE) return
        if (restRule == RestRule.LIMITED && gapMs <= restLimitMs) return
        breakSegment()
    }

    /** 이어 달리기 뒤 저장된 값으로 되돌린다. */
    fun restore(
        current: Long,
        max: Long?,
        goalAchieved: Boolean?,
    ) {
        currentMs = current
        maxMs = max ?: 0
        // 저장값만으로는 지금 구간 전의 최대를 알 수 없다. 최대가 지금 구간보다 크면 그건 앞 구간의 값이다.
        maxBeforeSegment = if (maxMs > current) maxMs else 0
        achieved = goalAchieved == true
    }

    /** 지금 연속 구간 기준 남은 시간. 달성 뒤 0. 시간 축이 아니면 null. */
    fun remainingMs(): Long? {
        val goal = goalMs ?: return null
        if (!enabled) return null
        return if (achieved) 0 else (goal - currentMs).coerceAtLeast(0)
    }

    companion object {
        /** 시간 축 기록 유지·도전이면 연속 이동을 센다. 측정은 세지 않는다. */
        fun forRun(
            kind: RunKind,
            goalSnapshot: GoalSnapshot,
            journeyKind: JourneyKind? = null,
            targetDistanceMeters: Double? = null,
        ): ContinuousMovingTracker {
            val goal = goalSnapshot.goal
            val stage = kind == RunKind.MAINTENANCE || kind == RunKind.CHALLENGE
            val enabled = stage && goal?.axis == Axis.DURATION && journeyKind != JourneyKind.REDUCE
            val distanceGoal =
                CompletionEvaluator
                    .targetDistance(kind, goalSnapshot, targetDistanceMeters, journeyKind)
                    .takeIf { stage && journeyKind == JourneyKind.HOLD && goal?.axis == Axis.DISTANCE }
            val restRule =
                when {
                    !stage -> RestRule.BREAK
                    journeyKind == JourneyKind.EXTEND -> RestRule.CONTINUE
                    journeyKind == JourneyKind.HOLD -> RestRule.LIMITED
                    else -> RestRule.BREAK
                }
            return ContinuousMovingTracker(enabled, goal?.durationMs.takeIf { enabled }, distanceGoal, restRule)
        }
    }
}
