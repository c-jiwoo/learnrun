package com.learnrun.core.domain.assessment

import com.learnrun.core.domain.stage.Vdot
import kotlin.math.ceil

/**
 * 측정 기록의 VDOT로 환산한 목표 거리 예상 기록(research R7·R8). 초 단위로 올린다.
 * VDOT 식은 004 [Vdot]을 그대로 쓰고 003에 두지 않는다. [MeasurementCalculator]의 estimatedTargetTimeMs가 쓴다.
 * 측정 거리·시간이 0 이하이면 [Vdot.of]가 [IllegalArgumentException]을 던진다. 호출부는 유효 측정에서만 부른다.
 */
object ExpectedRecord {
    // 부동소수 오차로 30:00.000000001이 30:01로 올라가지 않게 아주 작은 값을 빼고 올린다.
    private const val EPSILON = 1e-6

    fun of(
        measuredDistanceMeters: Double,
        measuredMs: Long,
        targetDistanceMeters: Double,
    ): Long {
        val ms =
            if (measuredDistanceMeters == targetDistanceMeters) {
                measuredMs.toDouble()
            } else {
                Vdot.durationMs(Vdot.of(measuredDistanceMeters, measuredMs.toDouble()), targetDistanceMeters)
            }
        return ceil(ms / 1_000.0 - EPSILON).toLong() * 1_000
    }
}
