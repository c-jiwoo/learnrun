package com.learnrun.core.domain.model.run

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validated
import com.learnrun.core.domain.model.Id
import java.time.Instant

/** 1.1.0 gapSplits 확정값의 고도 출처. DEM 실패면 DEVICE로 006 값을 유지한다. */
enum class GapSource {
    DEM,
    DEVICE,
    NONE,
}

enum class ImprovementKind {
    FATIGUE,
    VARIATION,
    FAST,
    SLOW,
    NONE,
}

/** 1.1.0 고칠 점 하나와 근거 숫자(009 FR-017). 문구는 phraseKey로 다시 만든다. */
data class Improvement(
    val kind: ImprovementKind,
    val phraseKey: String,
    val numbers: Map<String, Double>,
)

data class ElevationPoint(
    val distanceMeters: Double,
    val elevationMeters: Double?,
)

/** 1.1.0 DEM 고도 프로필. 10m 간격, 최대 4,000점. 조회 실패면 report에 null로 둔다. */
data class ElevationProfile(
    val dataset: String,
    val points: List<ElevationPoint>,
    val fetchedAt: Instant,
) {
    fun validate(): DomainResult<ElevationProfile> =
        validated {
            check(points.size <= MAX_POINTS, "points", ValidationCodes.OUT_OF_RANGE)
            points.forEachIndexed { index, point ->
                number(point.distanceMeters, "points[$index].distanceMeters", min = 0.0)
                number(point.elevationMeters, "points[$index].elevationMeters")
            }
        }

    companion object {
        const val MAX_POINTS = 4_000
    }
}

/** 칼로리 추정 근거(data-model 7절). 계산할 수 없으면 행 자체가 없다. */
data class CalorieEstimate(
    val runId: Id,
    val weightKg: Double,
    val weightSource: WeightSource,
    val movingMs: Long,
    val paceSecPerKm: Double?,
    val metVersion: String,
    val caloriesKcal: Double,
    val calculatedAt: Instant,
) {
    fun validate(): DomainResult<CalorieEstimate> =
        validated {
            number(weightKg, "weightKg", exclusiveMin = 0.0)
            atLeast(movingMs, 0, "movingMs")
            number(paceSecPerKm, "paceSecPerKm", exclusiveMin = 0.0)
            number(caloriesKcal, "caloriesKcal", min = 0.0)
        }
}

/** 목표 거리 실측 기록(data-model 8절). 미완주면 행이 없고 예상 기록으로 대체하지 않는다. */
data class TargetDistanceMeasurement(
    val runId: Id,
    val targetDistanceMeters: Double,
    val movingMs: Long,
    val reachedAt: Instant,
    val calculatedAt: Instant,
    val ruleVersion: String,
) {
    fun validate(): DomainResult<TargetDistanceMeasurement> =
        validated {
            number(targetDistanceMeters, "targetDistanceMeters", exclusiveMin = 0.0)
            atLeast(movingMs, 0, "movingMs")
        }
}

/** 1.6.0 고정 시간 안 거리(data-model 8-1절). 009가 종료 때 한 번 계산해 저장한다. */
data class FixedTimeDistanceMeasurement(
    val runId: Id,
    val fixedDurationMs: Long,
    val distanceMeters: Double,
    val reachedAt: Instant,
    val calculatedAt: Instant,
    val ruleVersion: String,
) {
    fun validate(): DomainResult<FixedTimeDistanceMeasurement> =
        validated {
            atLeast(fixedDurationMs, 1, "fixedDurationMs")
            number(distanceMeters, "distanceMeters", min = 0.0)
            notBefore(reachedAt, calculatedAt, "calculatedAt")
            check(ruleVersion.isNotBlank(), "ruleVersion", ValidationCodes.INVALID_FORMAT)
        }
}

/** report 영역(openapi Report). 009가 보충하며 확정 결과는 재열람 때 다시 계산하지 않는다. */
data class Report(
    val perceivedExertion: Int?,
    val inRangeTimeRatio: Double?,
    @Deprecated("1.1.0부터 splitPaceCv를 쓴다. 새 기록은 null로 둔다.")
    val splitPaceVariationSecPerKm: Double?,
    // 1.1.0. 1km GAP 구간 페이스 변동계수(0~1). 완주 구간 2개 미만이면 null. 통과에 쓰지 않는다.
    val splitPaceCv: Double?,
    val passed: Boolean?,
    val calories: CalorieEstimate?,
    val targetDistanceMeasurement: TargetDistanceMeasurement?,
    val recommendation: Recommendation?,
    val ruleVersion: String,
    // 이하 1.1.0.
    val improvement: Improvement?,
    val gapSource: GapSource?,
    val elevationProfile: ElevationProfile?,
    val fixedTimeDistanceMeasurement: FixedTimeDistanceMeasurement? = null,
) {
    @Suppress("DEPRECATION")
    fun validate(): DomainResult<Report> =
        validated {
            inRange(perceivedExertion, 1..5, "perceivedExertion")
            number(inRangeTimeRatio, "inRangeTimeRatio", range = 0.0..1.0)
            number(splitPaceVariationSecPerKm, "splitPaceVariationSecPerKm", min = 0.0)
            number(splitPaceCv, "splitPaceCv", range = 0.0..1.0)
            calories?.let { nested("calories", it.validate()) }
            targetDistanceMeasurement?.let { nested("targetDistanceMeasurement", it.validate()) }
            fixedTimeDistanceMeasurement?.let { nested("fixedTimeDistanceMeasurement", it.validate()) }
            recommendation?.let { nested("recommendation", it.validate()) }
            improvement?.numbers?.forEach { (key, value) -> number(value, "improvement.numbers.$key") }
            elevationProfile?.let { nested("elevationProfile", it.validate()) }
        }
}
