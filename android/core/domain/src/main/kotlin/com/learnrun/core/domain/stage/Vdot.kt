package com.learnrun.core.domain.stage

import kotlin.math.exp

/**
 * 004 research §13의 Daniels–Gilbert VDOT. 거리·시간 하나로 점수를 내고, 점수로 다른 시간·거리의 예상 값을 역산한다.
 * 반올림은 하지 않는다. 10m 내림·1초 올림은 호출 측(여정 계산)이 정한다.
 */
object Vdot {
    private const val MS_PER_MINUTE = 60_000.0
    private const val MAX_BISECTION_STEPS = 400
    private const val MAX_BRACKET_STEPS = 200

    /** `v = d / t`(m/min), `VO2 = −4.60 + 0.182258v + 0.000104v²`, `pct = 0.8 + 0.1894393e^(−0.012778t) + 0.2989558e^(−0.1932605t)`. */
    fun of(
        distanceMeters: Double,
        durationMs: Double,
    ): Double {
        requirePositive(distanceMeters, "distanceMeters")
        requirePositive(durationMs, "durationMs")
        return score(distanceMeters, durationMs)
    }

    /** 같은 VDOT로 [durationMs] 동안 달릴 수 있는 예상 거리(m). 거리가 늘면 VDOT가 오르므로 이분법으로 푼다. */
    fun distanceMeters(
        vdot: Double,
        durationMs: Double,
    ): Double {
        requirePositive(vdot, "vdot")
        requirePositive(durationMs, "durationMs")
        var low = 0.0
        var high = 1_000.0
        var expand = 0
        while (score(high, durationMs) < vdot) {
            low = high
            high *= 2.0
            require(++expand < MAX_BRACKET_STEPS) { "The distance for VDOT $vdot is out of range" }
        }
        return bisect(low, high) { score(it, durationMs) >= vdot }
    }

    /** 같은 VDOT로 [distanceMeters]를 달리는 예상 기록(ms). 시간이 늘면 VDOT가 내려가므로 이분법으로 푼다. */
    fun durationMs(
        vdot: Double,
        distanceMeters: Double,
    ): Double {
        requirePositive(vdot, "vdot")
        requirePositive(distanceMeters, "distanceMeters")
        var low = 1.0
        var high = MS_PER_MINUTE
        var expand = 0
        while (score(distanceMeters, low) < vdot) {
            high = low
            low /= 2.0
            require(++expand < MAX_BRACKET_STEPS) { "The duration for VDOT $vdot is out of range" }
        }
        while (score(distanceMeters, high) > vdot) {
            low = high
            high *= 2.0
            require(++expand < MAX_BRACKET_STEPS) { "The duration for VDOT $vdot is out of range" }
        }
        return bisect(low, high) { score(distanceMeters, it) <= vdot }
    }

    private fun score(
        distanceMeters: Double,
        durationMs: Double,
    ): Double {
        val minutes = durationMs / MS_PER_MINUTE
        val velocity = distanceMeters / minutes
        val vo2 = -4.60 + 0.182258 * velocity + 0.000104 * velocity * velocity
        val percent = 0.8 + 0.1894393 * exp(-0.012778 * minutes) + 0.2989558 * exp(-0.1932605 * minutes)
        return vo2 / percent
    }

    /** [isHigh]가 low에서 거짓, high에서 참인 경계를 부동소수 한계까지 좁힌다. */
    private inline fun bisect(
        low: Double,
        high: Double,
        isHigh: (Double) -> Boolean,
    ): Double {
        var lo = low
        var hi = high
        repeat(MAX_BISECTION_STEPS) {
            val mid = lo + (hi - lo) / 2.0
            if (mid <= lo || mid >= hi) return mid
            if (isHigh(mid)) hi = mid else lo = mid
        }
        return lo + (hi - lo) / 2.0
    }

    private fun requirePositive(
        value: Double,
        name: String,
    ) {
        require(value.isFinite() && value > 0.0) { "$name must be a positive finite number" }
    }
}
