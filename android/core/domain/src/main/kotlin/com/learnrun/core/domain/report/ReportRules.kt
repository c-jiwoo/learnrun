package com.learnrun.core.domain.report

import com.learnrun.core.domain.report.calorie.MetCalorieEstimator
import com.learnrun.core.domain.report.calorie.MetCalorieRules
import com.learnrun.core.domain.report.judge.SplitPaceVariationRules

/**
 * 009 판정 규칙 값(research 13절 초안). 필드 이름은 `shared/rules/report-rules.json` 키와 같다.
 * T008 `ReportRuleSet`(JSON 생성 결과)이 생기면 그 값으로 이 객체를 만들어 넘긴다. 그 전까지는 기본값이 초안 값이다.
 */
data class ReportRules(
    val version: String = VERSION,
    // 범위 안 시간 비율 통과 기준(FR-003).
    val passRatio: Double = 0.70,
    // RECORD 축 기록 도전은 실측 기록이 목표 기록 이하여야 통과다(FR-035 초안).
    val recordChallengeRequiresTargetTime: Boolean = true,
    // 이 값 이상이면 "큰 구간 페이스 변동 폭"(FR-017).
    val largeVariationCv: Double = 0.08,
    // 고름 / 보통 / 들쭉날쭉 경계. [0] 미만 고름, [1] 이상 들쭉날쭉.
    val variationBands: List<Double> = listOf(0.04, 0.08),
    val challengeRecommendRatio: Double = 0.95,
    val suppressRpeMin: Int = 4,
    val suppressCheckInFatigueMin: Int = 4,
    // 짧은 기록 기준(FR-006). 둘 중 하나라도 못 채우면 짧은 기록이다.
    val minDistanceMeters: Double = 500.0,
    val minMovingMs: Long = 180_000,
    val paceSmoothingMs: Long = 10_000,
    val chartMaxPoints: Int = 600,
    val defaultWeightKg: Double = 65.0,
    // 범위 밖 시간이 판정 시간의 이 비율 이상이면 빠름·느림 고칠 점 후보다.
    val outOfRangeFixRatio: Double = 0.10,
    val demTimeoutMs: Long = 1_500,
    val demSampleSpacingMeters: Double = 10.0,
    val demMaxPoints: Int = 4_000,
    val metVersion: String = MetCalorieEstimator.MET_VERSION,
    // 기록 카드 가로·세로(px).
    val cardSizePx: List<Int> = listOf(1_080, 1_350),
) {
    init {
        require(variationBands.size == 2 && variationBands[0] <= variationBands[1]) { "variationBands는 오름차순 두 값이다: $variationBands" }
        require(cardSizePx.size == 2) { "cardSizePx는 가로·세로 두 값이다: $cardSizePx" }
    }

    fun splitPaceVariationRules(): SplitPaceVariationRules =
        SplitPaceVariationRules(
            evenBelowCv = variationBands[0],
            unevenFromCv = variationBands[1],
            largeVariationCv = largeVariationCv,
        )

    fun metCalorieRules(): MetCalorieRules = MetCalorieRules(version = metVersion, defaultWeightKg = defaultWeightKg)

    companion object {
        const val VERSION = "report-1.0.0"
    }
}
