package com.learnrun.core.domain.tracking

/**
 * 멈춤·재개 판정(research 7절). 멈춤(판정 제외)·003 20초 멈춤이 같은 기준을 쓴다.
 * 멈춤 구간을 여닫는 일은 부르는 쪽(엔진)이 한다. 1초마다 [update]를 부른다.
 *
 * - 멈춤: Doppler 속도 3점 중앙값 < 1.5km/h가 5초. 느려진 뒤 최근 5초에 3보 이상 걸었고 속도가 1km/h 이상이면 멈춤으로 보지 않는다(걷기 보호).
 *   속도가 1km/h 미만이면 걸음이 있어도 멈춤으로 센다. 제자리에서 휴대폰을 흔들면 걸음만 잡히기 때문이다(T186).
 * - 재개: 속도 ≥ 3km/h가 3초, 또는 3초 연속 걸음 + 속도 ≥ 1.5km/h.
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
    private val walkingMinMps = config.walkingMinSpeedKmh / 3.6
    private val speeds = ArrayDeque<Double>()
    private val steps = ArrayDeque<Pair<Long, Double>>()
    private var slowSinceMs: Long? = null
    private var fastSinceMs: Long? = null
    private var walkSinceMs: Long? = null
    private var stoppedSinceMs: Long? = null
    private var closedStoppedMs = 0L
    private var lastSpeedAtMs: Long? = null

    val stopped: Boolean get() = stoppedSinceMs != null

    /** 아직 멈춤으로 확정하지 않은 구간. 거리 버티기는 이 시각부터의 거리를 보류한다. */
    val pendingStopSinceMs: Long? get() = slowSinceMs.takeUnless { stopped }

    /** 재개가 확정되면 포함할 수 있는 첫 이동 시각. 멈춤 중의 잡음은 여기에 포함하지 않는다. */
    val pendingResumeSinceMs: Long?
        get() {
            if (!stopped) return null
            val median = speeds.sorted().getOrNull(speeds.size / 2) ?: return null
            return listOfNotNull(fastSinceMs, walkSinceMs.takeIf { median >= stopMps }).minOrNull()
        }

    /** [elapsedMs]는 달리기 경과 시간, [speedMps]는 이번 초 Doppler 속도, [totalSteps]는 걸음 카운터 누적값(없으면 null). */
    fun update(
        elapsedMs: Long,
        speedMps: Double?,
        totalSteps: Double?,
    ): Result {
        totalSteps?.let { recordSteps(elapsedMs, it) }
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
                return null
            }
            val slow = slowSinceMs ?: now
            // 느려진 뒤 최근 5초에 3보 이상 걸었고 속도가 걷기 하한 이상이면 걷는 중이다. 느려진 시각을 지금으로 옮겨 다시 센다.
            val walked = stepsBetween(maxOf(slow, now - config.walkingStepWindowMs), now)
            val candidate = if (walked >= config.walkingMinSteps && median >= walkingMinMps) now else slow
            slowSinceMs = candidate
            // 1Hz 샘플 하나가 1초를 대표한다. 5번째 느린 초에 5초가 찬다.
            if (now - candidate + SECOND_MS < config.stopHoldMs) return null
            stoppedSinceMs = candidate
            fastSinceMs = null
            return Transition.Stopped(candidate)
        }

        fastSinceMs = if (median >= resumeMps) fastSinceMs ?: now else null
        val fastResume = fastSinceMs?.takeIf { now - it + SECOND_MS >= config.resumeHoldMs }
        val walkResume = walkSinceMs?.takeIf { now - it + SECOND_MS >= config.resumeHoldMs && median >= stopMps }
        val resumedAt = listOfNotNull(fastResume, walkResume).minOrNull() ?: return null
        closedStoppedMs += resumedAt - since
        stoppedSinceMs = null
        slowSinceMs = null
        fastSinceMs = null
        return Transition.Resumed(resumedAt)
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
    }
}
