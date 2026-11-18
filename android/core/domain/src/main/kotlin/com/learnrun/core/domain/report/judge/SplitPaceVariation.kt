package com.learnrun.core.domain.report.judge

import com.learnrun.core.domain.model.run.Split
import kotlin.math.sqrt

/** 구간 페이스 변동계수 규칙(research 3·13절 초안 값). P2 `ReportRuleSet`이 생기면 그 값으로 만든다. */
data class SplitPaceVariationRules(
    val splitMeters: Double = 1_000.0,
    /** 이 값 미만이면 고름. */
    val evenBelowCv: Double = 0.04,
    /** 이 값 이상이면 들쭉날쭉. */
    val unevenFromCv: Double = 0.08,
    /** 이 값 이상이면 "큰 변동 폭"이고 고칠 점 후보가 된다(FR-017). */
    val largeVariationCv: Double = 0.08,
)

/** 화면 "구간 페이스 고르기"의 고름 정도. */
enum class SplitPaceEvenness {
    EVEN,
    MODERATE,
    UNEVEN,
}

/** 변동계수와 화면·고칠 점에 쓰는 해석. [cv]는 001 1.1.0 `Report.splitPaceCv`에 그대로 저장한다. */
data class SplitPaceVariationResult(
    val cv: Double,
    val evenness: SplitPaceEvenness,
    val large: Boolean,
)

/**
 * 1km GAP 구간 페이스 변동계수(research 3절). 1km를 다 채우고 페이스가 있는 구간만 골라 모표준편차 ÷ 평균을 낸다.
 * 남은 구간이 2개 미만이면 null이다. 통과 판정에는 쓰지 않는다.
 */
class SplitPaceVariation(
    private val rules: SplitPaceVariationRules = SplitPaceVariationRules(),
) {
    /** 확정 `gapSplits`로 계산하고, GAP 구간이 없으면 원 `splits`로 계산한다. */
    fun evaluate(
        gapSplits: List<Split>,
        splits: List<Split>,
    ): SplitPaceVariationResult? {
        val cv = cv(gapSplits.ifEmpty { splits }) ?: return null
        return SplitPaceVariationResult(cv, evenness(cv), cv >= rules.largeVariationCv)
    }

    fun cv(splits: List<Split>): Double? {
        val paces =
            splits
                .filter { it.distanceMeters >= rules.splitMeters - FULL_SPLIT_TOLERANCE_METERS }
                .mapNotNull { it.paceSecPerKm }
        if (paces.size < 2) return null
        val mean = paces.average()
        if (mean <= 0) return null
        val variance = paces.sumOf { (it - mean) * (it - mean) } / paces.size
        return sqrt(variance) / mean
    }

    fun evenness(cv: Double): SplitPaceEvenness =
        when {
            cv < rules.evenBelowCv -> SplitPaceEvenness.EVEN
            cv < rules.unevenFromCv -> SplitPaceEvenness.MODERATE
            else -> SplitPaceEvenness.UNEVEN
        }

    private companion object {
        // 구간 거리는 경계 보간으로 정확히 1,000m지만 부동소수 오차만큼 여유를 둔다.
        const val FULL_SPLIT_TOLERANCE_METERS = 1e-6
    }
}
