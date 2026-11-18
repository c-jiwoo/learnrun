package com.learnrun.core.domain.onboarding

import com.learnrun.core.domain.model.stage.MeasurementResult

/**
 * RECORD 목표 기록을 비울 때 보여 주는 추천값(research R9). 003이 측정 때 저장한 예상 기록을 그대로 쓰고 다시 계산하지 않는다.
 * 사용자가 고를 때만 목표 기록에 넣는다.
 */
object RecordGoalSuggestion {
    /** [lastValid]는 마지막 유효 측정이다. 측정 목표 거리와 [targetDistanceMeters]가 같을 때만 추천한다. */
    fun suggest(
        lastValid: MeasurementResult?,
        targetDistanceMeters: Double,
    ): Long? =
        lastValid
            ?.takeIf { it.valid && it.goal?.distanceMeters == targetDistanceMeters }
            ?.estimatedTargetTimeMs
}
