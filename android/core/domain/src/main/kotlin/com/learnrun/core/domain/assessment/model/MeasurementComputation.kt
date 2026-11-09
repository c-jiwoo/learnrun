package com.learnrun.core.domain.assessment.model

import com.learnrun.core.domain.model.stage.MeasurementEndReason

/** [com.learnrun.core.domain.assessment.MeasurementCalculator] 결과. 같은 run이면 항상 같다(FR-010). */
data class MeasurementComputation(
    val sustainedMs: Long,
    val distanceMeters: Double,
    val comfortablePaceSecPerKm: Double?,
    val endReason: MeasurementEndReason,
    val valid: Boolean,
    val invalidReason: InvalidReason?,
    // RECORD 축 유효 측정에서 측정 거리 < 목표 거리일 때만(research R7).
    val estimatedTargetTimeMs: Long?,
    // WALK_RUN에서 멈춤 없이 이어 달린 가장 긴 달리기 조각(FR-013). 걷기 구간은 넣지 않고, 그 밖의 구성은 null이다.
    val longestRunMs: Long? = null,
    val longestRunMeters: Double? = null,
)

/**
 * 무효 사유 코드(research R6). 여러 개면 선언 순서대로 첫 번째를 쓴다.
 * 001 MeasurementResult.invalidReason 문자열에는 [name]을 넣는다.
 */
enum class InvalidReason {
    PERMISSION_REVOKED,
    POOR_GPS,
    SHORT_MOVING_TIME,
    SHORT_DISTANCE,
    ;

    companion object {
        /** 모르는 코드는 null이다. 001 샘플의 `APP_EXIT`·`TOO_SHORT`처럼 003 코드가 아닌 값이 올 수 있다. */
        fun parse(code: String?): InvalidReason? = entries.firstOrNull { it.name == code }
    }
}
