package com.learnrun.core.domain.stage

import kotlin.math.ln

/**
 * 004 FR-010·research §17 세계 기록 기준. [StageRuleConfig.worldRecords]만 읽고 수치를 따로 두지 않는다.
 * `LadderCalculator`의 단계 끝내기, `JourneyRules.clampToLimits`, 002 `GoalInputValidator`가 같이 쓴다.
 *
 * 표준 거리는 표의 기록이 그대로 한계다. 그 사이 거리는 양옆 표준 거리 기록의 VDOT를 log(거리)로 선형 보간한
 * 점수의 예상 기록이고, 가장 짧은 표준 거리보다 짧거나 가장 긴 표준 거리보다 길면 끝 기록의 VDOT를 쓴다.
 * 한계와 같은 값은 범위 밖이다. 성별은 구분하지 않는다.
 */
class WorldRecordLimit(
    private val config: StageRuleConfig = StageRuleConfig.DEFAULT,
) {
    private val records = config.worldRecords.sortedBy { it.distanceMeters }
    private val scores = records.map { Vdot.of(it.distanceMeters, it.recordMs.toDouble()) }

    init {
        require(records.isNotEmpty()) { "The world record table is empty" }
        require(records.zipWithNext().all { (a, b) -> a.distanceMeters < b.distanceMeters }) {
            "World record distances must be distinct"
        }
    }

    /** [distanceMeters]에서 한계로 쓰는 VDOT 점수. */
    fun vdotLimit(distanceMeters: Double): Double {
        requirePositive(distanceMeters, "distanceMeters")
        if (distanceMeters <= records.first().distanceMeters) return scores.first()
        if (distanceMeters >= records.last().distanceMeters) return scores.last()
        val upper = records.indexOfFirst { it.distanceMeters >= distanceMeters }
        if (records[upper].distanceMeters == distanceMeters) return scores[upper]
        val lower = upper - 1
        val weight =
            (ln(distanceMeters) - ln(records[lower].distanceMeters)) /
                (ln(records[upper].distanceMeters) - ln(records[lower].distanceMeters))
        return scores[lower] + (scores[upper] - scores[lower]) * weight
    }

    /** 거리별 최소 기록(ms). 목표 기록은 이 값보다 느려야 한다. */
    fun minRecordMs(distanceMeters: Double): Double {
        requirePositive(distanceMeters, "distanceMeters")
        records.firstOrNull { it.distanceMeters == distanceMeters }?.let { return it.recordMs.toDouble() }
        return Vdot.durationMs(vdotLimit(distanceMeters), distanceMeters)
    }

    /** 시간별 최대 거리(m). 한계 기록이 [durationMs]와 같아지는 거리이며, 목표 거리는 이 값보다 짧아야 한다. */
    fun maxDistanceMeters(durationMs: Long): Double {
        require(durationMs > 0L) { "durationMs must be positive" }
        val target = durationMs.toDouble()
        var low = 0.0
        var high = records.first().distanceMeters
        var expand = 0
        while (minRecordMs(high) < target) {
            low = high
            high *= 2.0
            require(++expand < MAX_BRACKET_STEPS) { "The world record distance for $durationMs ms is out of range" }
        }
        repeat(MAX_BISECTION_STEPS) {
            val mid = low + (high - low) / 2.0
            if (mid <= low || mid >= high) return mid
            if (minRecordMs(mid) >= target) high = mid else low = mid
        }
        return low + (high - low) / 2.0
    }

    /** 거리 고정 목표 기록이 한계보다 느린지. 한계와 같으면 범위 밖이다. */
    fun isRecordInRange(
        distanceMeters: Double,
        recordMs: Long,
    ): Boolean = recordMs - minRecordMs(distanceMeters) > config.tolerance

    /** 시간 고정 목표 거리가 한계보다 짧은지. 한계와 같으면 범위 밖이다. */
    fun isDistanceInRange(
        durationMs: Long,
        distanceMeters: Double,
    ): Boolean {
        requirePositive(distanceMeters, "distanceMeters")
        return maxDistanceMeters(durationMs) - distanceMeters > config.tolerance
    }

    private fun requirePositive(
        value: Double,
        name: String,
    ) {
        require(value.isFinite() && value > 0.0) { "$name must be a positive finite number" }
    }

    private companion object {
        const val MAX_BISECTION_STEPS = 400
        const val MAX_BRACKET_STEPS = 200
    }
}
