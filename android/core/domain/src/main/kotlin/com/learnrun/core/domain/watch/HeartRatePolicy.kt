package com.learnrun.core.domain.watch

import com.learnrun.core.domain.model.run.HeartRateSample
import java.time.Duration

/** 워치 심박 게이지의 기준 최대 심박(013 FR-031). 나이가 없으면 190에 [estimated]=true. */
data class HeartRateBasis(
    val maxHeartRate: Int,
    val estimated: Boolean,
)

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
}
