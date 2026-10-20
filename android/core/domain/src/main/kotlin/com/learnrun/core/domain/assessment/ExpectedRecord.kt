package com.learnrun.core.domain.assessment

import kotlin.math.ceil

/**
 * 편한 페이스로 목표 거리를 달렸을 때의 예상 기록(research R7). 초 단위로 올린다.
 * [MeasurementCalculator]의 estimatedTargetTimeMs와 [LadderRecommender]의 기록 줄이기 기본값이 같은 식을 쓴다.
 */
object ExpectedRecord {
    // 부동소수 오차로 30:00.000000001이 30:01로 올라가지 않게 아주 작은 값을 빼고 올린다.
    private const val EPSILON = 1e-6

    fun of(
        comfortablePaceSecPerKm: Double,
        targetDistanceMeters: Double,
    ): Long {
        val seconds = comfortablePaceSecPerKm * targetDistanceMeters / 1_000.0
        return ceil(seconds - EPSILON).toLong() * 1_000
    }
}
