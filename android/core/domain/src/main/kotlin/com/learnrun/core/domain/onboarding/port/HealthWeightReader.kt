package com.learnrun.core.domain.onboarding.port

import java.time.LocalDate

/**
 * Health Connect 최근 체중 읽기. 원본은 013이고 002는 사용 계약만 둔다(contracts/android-interfaces.md).
 * 013이 다른 signature를 정하면 그쪽을 따른다.
 */
interface HealthWeightReader {
    /** 연결·권한이 없으면 null. 002는 30~200kg 밖이면 기본값으로 쓰지 않는다(FR-011). */
    suspend fun latest(): WeightReading?
}

data class WeightReading(
    val weightKg: Double,
    val measuredOn: LocalDate,
)
