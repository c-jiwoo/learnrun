package com.learnrun.core.domain.watch

import com.learnrun.core.domain.model.run.HeartRateSample
import java.time.Duration
import kotlin.math.ceil

/** 심박 구간 기준 최대 심박(013 FR-031). 나이가 없으면 190에 [estimated]=true. */
data class HeartRateBasis(
    val maxHeartRate: Int,
    val estimated: Boolean,
)

/** 최대 심박 대비 비율로 나눈 심박 구간(013 FR-031 표). [maxRatio]가 null이면 위로 끝이 없다. */
enum class HeartRateZone(
    val minRatio: Double,
    val maxRatio: Double?,
) {
    Z1(0.50, 0.60),
    Z2(0.60, 0.70),
    Z3(0.70, 0.80),
    Z4(0.80, 0.90),
    Z5(0.90, null),
}

/**
 * 심박 시계열을 저장·표시·소비할 때 같이 쓰는 순수 정책(013 data-model 8절). 임계값은 모두 초안 값이다.
 *
 * - 0 이하 심박은 입력 경계에서 측정 실패로 제외한다. 양수 중 30~230bpm 밖이거나 센서 신뢰 불가인 값은 신뢰 못 함으로 남긴다(FR-013).
 * - 인접 샘플 간격이 10초를 넘으면 끊김으로 본다(FR-014).
 * - 최대 심박은 [HeartRateBasis]로 낸다. 생년이 없으면 190에 estimated=true다(FR-031).
 */
object HeartRatePolicy {
    val TRUSTED_BPM: IntRange = 30..230
    const val SPARSE_GAP_NANOS: Long = 10_000_000_000L
    const val DEFAULT_MAX_HEART_RATE = 190
    private const val AGE_BASE = 220

    fun isTrusted(
        bpm: Int?,
        sensorTrusted: Boolean = true,
    ): Boolean = sensorTrusted && (bpm == null || bpm in TRUSTED_BPM)

    /** 표시 전용 비율. 결측·신뢰 불가 값은 채우지 않고 기준 최대치를 넘으면 링만 100%로 제한한다. */
    fun gaugeProgress(
        bpm: Int?,
        maxHeartRateBpm: Int?,
        sensorTrusted: Boolean = true,
    ): Float? {
        if (bpm == null || !isTrusted(bpm, sensorTrusted) || maxHeartRateBpm == null || maxHeartRateBpm <= 0) return null
        return (bpm.toFloat() / maxHeartRateBpm).coerceIn(0f, 1f)
    }

    /** 생년은 연도만 있어 올해 생일이 지났는지는 보지 않는다. */
    fun maxHeartRate(
        birthYear: Int?,
        currentYear: Int,
    ): HeartRateBasis =
        if (birthYear == null || birthYear > currentYear) {
            HeartRateBasis(DEFAULT_MAX_HEART_RATE, estimated = true)
        } else {
            HeartRateBasis(AGE_BASE - (currentYear - birthYear), estimated = false)
        }

    /** 50% 미만이면 어느 구간도 아니다. 경계값은 위 구간에 넣는다. */
    fun zoneOf(
        bpm: Int,
        basis: HeartRateBasis,
    ): HeartRateZone? = HeartRateZone.entries.lastOrNull { bpm >= lowerBound(it, basis) }

    /** 구간의 bpm 범위. 하한은 올리고, 상한은 다음 구간 하한 바로 아래다. */
    fun bounds(
        zone: HeartRateZone,
        basis: HeartRateBasis,
    ): IntRange {
        val next = HeartRateZone.entries.getOrNull(zone.ordinal + 1)
        return lowerBound(zone, basis)..(next?.let { lowerBound(it, basis) - 1 } ?: Int.MAX_VALUE)
    }

    /** 단조 시각 목록에서 [SPARSE_GAP_NANOS]보다 넓은 빈 구간. 순서가 섞여 들어와도 시각 순으로 본다. */
    fun sparseGaps(elapsedNanos: List<Long>): List<LongRange> =
        elapsedNanos
            .sorted()
            .zipWithNext()
            .filter { (from, to) -> to - from > SPARSE_GAP_NANOS }
            .map { (from, to) -> from..to }

    /** 저장된 심박 사이에 10초를 넘는 간격이 있는지 확인한다. 보충 후에는 최신 표본으로 다시 계산한다. */
    fun hasSparseSamples(samples: List<HeartRateSample>): Boolean =
        samples.sortedBy { it.at }.zipWithNext().any { (from, to) ->
            Duration.between(from.at, to.at) > Duration.ofNanos(SPARSE_GAP_NANOS)
        }

    // 부동소수 오차로 120.00000001이 121이 되지 않게 정수 백분율로 계산한다.
    private fun lowerBound(
        zone: HeartRateZone,
        basis: HeartRateBasis,
    ): Int = ceil(basis.maxHeartRate * Math.round(zone.minRatio * PERCENT) / PERCENT.toDouble()).toInt()

    private const val PERCENT = 100
}
