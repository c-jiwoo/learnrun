package com.learnrun.core.domain.tracking

/**
 * 멈춤·재개 판정(research 7절). 멈춤(판정 제외)·003 20초 멈춤이 같은 기준을 쓴다.
 * 멈춤 구간을 여닫는 일은 부르는 쪽(엔진)이 한다. 1초마다 [update]를 부른다.
 *
 * - 멈춤: Doppler 속도 3점 중앙값 < 1.5km/h가 5초. 걸음은 멈춤을 막지 않는다. 제자리에서 휴대폰을 흔들면 걸음이 잡히기 때문이다(T235).
 * - 위치 멈춤: 위치가 기준점에서 5m 안에 15초 머물면 속도와 걸음에 관계없이 멈춤이다. 시작 시각은 기준점을 잡은 시각이다.
 *   흔들면 안테나가 실제로 움직여 Doppler 속도가 1~3km/h로 나올 수 있지만 위치는 멀어지지 않는다(T235).
 * - 재개: 속도 ≥ 3km/h가 3초, 또는 3초 연속 걸음 + 속도 ≥ 1.5km/h. 위치를 받고 있으면 멈춘 자리에서 5m를 넘게 벗어나야 한다(T235).
 * 속도가 없는 초(위치 없음·신호 불량)는 판정을 바꾸지 않는다. 속도가 2초 넘게 끊기면 그 전 표본으로 쌓던 멈춤·재개 후보를 버린다.
 * 끊긴 앞뒤의 느린 표본이 공백까지 멈춤으로, 빠른 표본이 공백까지 재개로 확정하지 않게 하기 위해서다(S15P31E104-602).
 */
class MotionDetector(
    private val config: TrackingRuleConfig = TrackingRuleConfig.DEFAULT,
) {
    sealed interface Transition {
        /** [startedAtMs]는 느려지기 시작한 시각(경과 ms)이다. 멈춤 구간·003 멈춤 시작 시각으로 쓴다. */
        data class Stopped(
            val startedAtMs: Long,
        ) : Transition

        /** [resumedAtMs]는 다시 움직이기 시작한 시각(경과 ms)이다. */
        data class Resumed(
            val resumedAtMs: Long,
        ) : Transition
    }

    data class Result(
        val stopped: Boolean,
        // 멈춘 상태면 느려지기 시작한 시각부터 지금까지. 아니면 0.
        val stoppedForMs: Long,
        val stoppedSinceMs: Long?,
        // 이번 달리기에서 멈춰 있던 시간의 합(지금 멈춤 포함).
        val totalStoppedMs: Long,
        val transition: Transition?,
    )

    private val stopMps = config.stopSpeedKmh / 3.6
    private val resumeMps = config.resumeSpeedKmh / 3.6
    private val speeds = ArrayDeque<Double>()
    private val steps = ArrayDeque<Pair<Long, Double>>()
    private var slowSinceMs: Long? = null
    private var fastSinceMs: Long? = null
    private var walkSinceMs: Long? = null
    private var stoppedSinceMs: Long? = null
    private var closedStoppedMs = 0L
    private var lastSpeedAtMs: Long? = null

    // 위치 기준점. 처음 몇 점의 평균을 중심으로 두고, 중심에서 반경을 벗어난 점이 오면 그 점에서 다시 잡는다.
    private var anchor: Anchor? = null
    private var lastPosition: LocationFix? = null
    private var lastPositionAtMs: Long? = null
    private var stopCenter: Spot? = null

    // 멈춘 뒤 위치가 멈춘 자리 가까이(반경의 절반)에 마지막으로 있던 시각. 재개 시각은 이보다 앞서지 않는다.
    private var lastNearSpotMs: Long? = null
    private var nowMs = 0L

    val stopped: Boolean get() = stoppedSinceMs != null

    /**
     * 멈춤 확정 전이지만 위치가 기준점 반경 안에 멈춤 확인 시간(5초) 넘게 머무는 중. 걸음·속도가 움직임을 가리켜도 제자리 흔들림으로 보고
     * 위치 필터가 흔들린 거리를 넣지 않는다(T235).
     */
    val holdingStill: Boolean get() = !stopped && anchorHeldMs(nowMs) >= config.stopHoldMs

    /** 아직 멈춤으로 확정하지 않은 구간. 거리 버티기는 이 시각부터의 거리를 보류한다. */
    val pendingStopSinceMs: Long?
        get() = if (stopped) null else listOfNotNull(slowSinceMs, anchor?.sinceMs?.takeIf { holdingStill }).minOrNull()

    /** 재개가 확정되면 포함할 수 있는 첫 이동 시각. 멈춤 중의 잡음은 여기에 포함하지 않는다. */
    val pendingResumeSinceMs: Long?
        get() {
            if (!stopped) return null
            val median = speeds.sorted().getOrNull(speeds.size / 2) ?: return null
            return listOfNotNull(fastSinceMs, walkSinceMs.takeIf { median >= stopMps }).minOrNull()
        }

    /**
     * [elapsedMs]는 달리기 경과 시간, [speedMps]는 이번 초 Doppler 속도, [totalSteps]는 걸음 카운터 누적값(없으면 null)이다.
     * [position]은 이번 초에 믿을 수 있는 최신 위치다. 없으면 위치 멈춤과 재개 때 벗어남 확인을 하지 않는다.
     */
    fun update(
        elapsedMs: Long,
        speedMps: Double?,
        totalSteps: Double?,
        position: LocationFix? = null,
    ): Result {
        nowMs = elapsedMs
        totalSteps?.let { recordSteps(elapsedMs, it) }
        position?.let { recordPosition(elapsedMs, it) }
        dropCandidatesAfterGap(elapsedMs)
        val transition = speedMps?.let { judge(elapsedMs, it) }
        return result(elapsedMs, transition)
    }

    /** 이어 달리기 뒤 상태를 다시 세운다. 직전 멈춤은 이어 가지 않는다. */
    fun reset(totalStoppedMs: Long = closedStoppedMs) {
        speeds.clear()
        steps.clear()
        slowSinceMs = null
        fastSinceMs = null
        walkSinceMs = null
        stoppedSinceMs = null
        closedStoppedMs = totalStoppedMs
        lastSpeedAtMs = null
        anchor = null
        lastPosition = null
        lastPositionAtMs = null
        stopCenter = null
        lastNearSpotMs = null
    }

    // 멈춤 여부는 그대로 두고 확정 전 후보만 버린다. 공백 뒤에는 새 표본으로 처음부터 센다.
    private fun dropCandidatesAfterGap(now: Long) {
        val last = lastSpeedAtMs ?: return
        if (now - last <= SPEED_GAP_MS) return
        speeds.clear()
        slowSinceMs = null
        fastSinceMs = null
        walkSinceMs = null
        lastSpeedAtMs = null
    }

    private fun judge(
        now: Long,
        speed: Double,
    ): Transition? {
        lastSpeedAtMs = now
        speeds.addLast(speed)
        while (speeds.size > SPEED_WINDOW) speeds.removeFirst()
        val median = speeds.sorted()[speeds.size / 2]
        updateWalkStreak(now)

        val since = stoppedSinceMs
        if (since == null) {
            if (median >= stopMps) {
                slowSinceMs = null
            } else {
                val slow = slowSinceMs ?: now
                slowSinceMs = slow
                // 1Hz 샘플 하나가 1초를 대표한다. 5번째 느린 초에 5초가 찬다.
                if (now - slow + SECOND_MS >= config.stopHoldMs) return stop(slow)
            }
            val held = anchor?.takeIf { anchorHeldMs(now) >= config.stationaryHoldMs } ?: return null
            return stop(held.sinceMs)
        }

        fastSinceMs = if (median >= resumeMps) fastSinceMs ?: now else null
        val fastResume = fastSinceMs?.takeIf { now - it + SECOND_MS >= config.resumeHoldMs }
        val walkResume = walkSinceMs?.takeIf { now - it + SECOND_MS >= config.resumeHoldMs && median >= stopMps }
        val candidate = listOfNotNull(fastResume, walkResume).minOrNull() ?: return null
        if (!leftStopSpot(now)) return null
        // 흔드는 동안에도 걸음·속도 조건은 채워질 수 있다. 재개는 멈춘 자리를 떠나기 시작한 때부터 센다.
        val resumedAt = maxOf(candidate, lastNearSpotMs ?: since)
        closedStoppedMs += resumedAt - since
        stoppedSinceMs = null
        slowSinceMs = null
        fastSinceMs = null
        stopCenter = null
        lastNearSpotMs = null
        // 다시 움직인 뒤 위치 멈춤은 새 기준점부터 센다.
        anchor = null
        return Transition.Resumed(resumedAt)
    }

    private fun stop(since: Long): Transition {
        stoppedSinceMs = since
        fastSinceMs = null
        // 멈춘 뒤 3초 연속 걸음은 멈춘 뒤의 걸음으로 다시 센다.
        walkSinceMs = null
        // 멈춘 자리는 기준점에 머문 점 전체의 평균이다. 기준점이 달리던 마지막 1~2초에 걸쳐도 그쪽으로 치우치지 않는다.
        stopCenter = anchor?.takeIf { it.centered }?.meanSpot() ?: lastPosition?.let { Spot(it.latitude, it.longitude) }
        lastNearSpotMs = stopCenter?.let { nowMs }
        return Transition.Stopped(since)
    }

    // 멈춘 자리를 알면 그 자리에서 반경을 넘게 벗어나야 재개한다. 위치를 받지 못하면 속도·걸음만 본다.
    private fun leftStopSpot(now: Long): Boolean {
        val center = stopCenter ?: return true
        val position = lastPosition?.takeIf { positionFresh(now) } ?: return true
        return center.distanceTo(position) > config.stationaryRadiusMeters
    }

    private fun recordPosition(
        now: Long,
        fix: LocationFix,
    ) {
        if (fix.elapsedRealtimeNanos == lastPosition?.elapsedRealtimeNanos) return
        // 위치가 끊겼다 다시 오면 기준점을 새로 잡는다. 공백을 건너 제자리로 보지 않는다.
        val gap = !positionFresh(now)
        lastPosition = fix
        lastPositionAtMs = now
        stopCenter?.takeIf { it.distanceTo(fix) <= config.stationaryRadiusMeters / 2 }?.let { lastNearSpotMs = now }
        val current = anchor
        if (current == null || gap || current.distanceTo(fix) > config.stationaryRadiusMeters) {
            anchor = Anchor(now, fix)
            return
        }
        current.add(fix)
    }

    private fun positionFresh(now: Long): Boolean = lastPositionAtMs?.let { now - it <= SPEED_GAP_MS } == true

    // 기준점 반경 안에 머문 시간. 중심이 잡히기 전이거나 위치가 끊겼으면 0이다.
    private fun anchorHeldMs(now: Long): Long {
        val current = anchor?.takeIf { it.centered && positionFresh(now) } ?: return 0
        return now - current.sinceMs + SECOND_MS
    }

    /**
     * 기준점. 반경을 벗어났는지는 처음 [CENTER_POINTS]개 점의 평균에서 잰다. 한 점의 흔들림에 덜 휘둘리고, 중심이 따라 움직이지 않아
     * 아주 천천히 멀어져도 언젠가 반경을 벗어난다. 기준점에 머문 점 전체의 평균은 멈춘 자리로 쓴다.
     */
    private class Anchor(
        val sinceMs: Long,
        first: LocationFix,
    ) {
        private var seedLat = first.latitude
        private var seedLon = first.longitude
        private var seedCount = 1
        private var allLat = first.latitude
        private var allLon = first.longitude
        private var allCount = 1

        val centered: Boolean get() = seedCount >= CENTER_POINTS

        fun add(fix: LocationFix) {
            allLat += fix.latitude
            allLon += fix.longitude
            allCount += 1
            if (centered) return
            seedLat += fix.latitude
            seedLon += fix.longitude
            seedCount += 1
        }

        fun distanceTo(fix: LocationFix): Double = Spot(seedLat / seedCount, seedLon / seedCount).distanceTo(fix)

        fun meanSpot(): Spot = Spot(allLat / allCount, allLon / allCount)
    }

    private class Spot(
        val latitude: Double,
        val longitude: Double,
    ) {
        fun distanceTo(fix: LocationFix): Double = Geo.distanceMeters(latitude, longitude, fix.latitude, fix.longitude)
    }

    private fun recordSteps(
        now: Long,
        total: Double,
    ) {
        steps.addLast(now to total)
        while (steps.size > 1 && now - steps.first().first > config.walkingStepWindowMs) steps.removeFirst()
    }

    private fun stepsBetween(
        fromMs: Long,
        toMs: Long,
    ): Double {
        val inWindow = steps.filter { it.first in fromMs..toMs }
        if (inWindow.size < 2) return 0.0
        return inWindow.last().second - inWindow.first().second
    }

    // 이번 초에 걸음이 늘었으면 연속 걸음을 잇는다.
    private fun updateWalkStreak(now: Long) {
        val stepped = stepsBetween(now - SECOND_MS, now) > 0
        walkSinceMs = if (stepped) walkSinceMs ?: now else null
    }

    private fun result(
        now: Long,
        transition: Transition?,
    ): Result {
        val since = stoppedSinceMs
        val current = since?.let { now - it } ?: 0L
        return Result(
            stopped = since != null,
            stoppedForMs = current,
            stoppedSinceMs = since,
            totalStoppedMs = closedStoppedMs + current,
            transition = transition,
        )
    }

    private companion object {
        const val SPEED_WINDOW = 3
        const val SECOND_MS = 1_000L

        // 1초 tick에서 속도 없는 초가 한 번이면 이어 보고, 두 번 이어지면 끊긴 것으로 본다.
        const val SPEED_GAP_MS = 2_000L

        const val CENTER_POINTS = 3
    }
}
