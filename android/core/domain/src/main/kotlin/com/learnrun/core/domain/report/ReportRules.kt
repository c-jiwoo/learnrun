package com.learnrun.core.domain.report

import com.learnrun.core.domain.report.calorie.MetCalorieRules
import com.learnrun.core.domain.report.judge.JudgementWindowRules
import com.learnrun.core.domain.report.judge.SplitPaceVariationRules

/**
 * 판정 엔진이 쓰는 009 규칙 값. 값의 원본은 [ReportRuleSet](`shared/rules/report-rules.json`) 하나이고,
 * 이 객체는 엔진·고칠 점 선택기가 쓰기 편한 모양으로 옮겨 둔 것이다. 기본값도 [ReportRuleSet.Default]에서 가져온다.
 * 앱은 [from]으로 주입받은 [ReportRuleSet]에서 만들고, 테스트는 생성자에 다른 값을 넣어 경계를 본다.
 */
data class ReportRules(
    val version: String = DEFAULT_SET.version,
    // 범위 안 시간 비율 통과 기준(FR-003).
    val passRatio: Double = DEFAULT_SET.passRatio,
    // 판정 창 규칙(FR-001·FR-003). 출발 구간 제외, 이동 평균, 느린 쪽 여유, 깊이 가드.
    val judgementWindow: JudgementWindowRules = windowRulesOf(DEFAULT_SET),
    // RECORD 축 기록 도전은 실측 기록이 목표 기록 이하여야 통과다(FR-035 초안).
    val recordChallengeRequiresTargetTime: Boolean = DEFAULT_SET.recordChallengeRequiresTargetTime,
    // 이 값 이상이면 "큰 구간 페이스 변동 폭"(FR-017).
    val largeVariationCv: Double = DEFAULT_SET.largeVariationCv,
    // 고름 / 보통 / 들쭉날쭉 경계. [0] 미만 고름, [1] 이상 들쭉날쭉.
    val variationBands: List<Double> =
        listOf(DEFAULT_SET.variationBands.evenBelowCv, DEFAULT_SET.variationBands.unevenFromCv),
    val challengeRecommendRatio: Double = DEFAULT_SET.challengeRecommendRatio,
    val suppressRpeMin: Int = DEFAULT_SET.suppressRpeMin,
    val suppressCheckInFatigueMin: Int = DEFAULT_SET.suppressCheckInFatigueMin,
    // 짧은 기록 기준(FR-006). 둘 중 하나라도 못 채우면 짧은 기록이다.
    val minDistanceMeters: Double = DEFAULT_SET.minDistanceMeters.toDouble(),
    val minMovingMs: Long = DEFAULT_SET.minMovingMs,
    val paceSmoothingMs: Long = DEFAULT_SET.paceSmoothingMs,
    val chartMaxPoints: Int = DEFAULT_SET.chartMaxPoints,
    val defaultWeightKg: Double = DEFAULT_SET.defaultWeightKg.toDouble(),
    // 범위 밖 시간이 판정 시간의 이 비율 이상이면 빠름·느림 고칠 점 후보다.
    val outOfRangeFixRatio: Double = DEFAULT_SET.outOfRangeFixRatio,
    val demTimeoutMs: Long = DEFAULT_SET.demTimeoutMs,
    val demSampleSpacingMeters: Double = DEFAULT_SET.demSampleSpacingMeters.toDouble(),
    val demMaxPoints: Int = DEFAULT_SET.demMaxPoints,
    val metVersion: String = DEFAULT_SET.metVersion,
    // 기록 카드 가로·세로(px).
    val cardSizePx: List<Int> = listOf(DEFAULT_SET.cardSizePx.width, DEFAULT_SET.cardSizePx.height),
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

    fun shortRunRules(): ShortRunRules = ShortRunRules(minDistanceMeters = minDistanceMeters, minMovingMs = minMovingMs)

    companion object {
        private val DEFAULT_SET: ReportRuleSet get() = ReportRuleSet.Default

        const val VERSION: String = ReportRuleSet.VERSION

        private fun windowRulesOf(set: ReportRuleSet): JudgementWindowRules =
            JudgementWindowRules(
                startExcludeMs = set.judgeStartExcludeMs,
                smoothingWindows = set.judgeSmoothingWindows,
                slowToleranceSecPerKm = set.judgeSlowToleranceSecPerKm.toDouble(),
                collapseWindows = set.collapseWindows,
                collapseMarginSecPerKm = set.collapseMarginSecPerKm.toDouble(),
                fastHintMarginSecPerKm = set.fastHintMarginSecPerKm.toDouble(),
            )

        /** [set] 값을 그대로 옮긴다. */
        fun from(set: ReportRuleSet): ReportRules =
            ReportRules(
                version = set.version,
                passRatio = set.passRatio,
                judgementWindow = windowRulesOf(set),
                recordChallengeRequiresTargetTime = set.recordChallengeRequiresTargetTime,
                largeVariationCv = set.largeVariationCv,
                variationBands = listOf(set.variationBands.evenBelowCv, set.variationBands.unevenFromCv),
                challengeRecommendRatio = set.challengeRecommendRatio,
                suppressRpeMin = set.suppressRpeMin,
                suppressCheckInFatigueMin = set.suppressCheckInFatigueMin,
                minDistanceMeters = set.minDistanceMeters.toDouble(),
                minMovingMs = set.minMovingMs,
                paceSmoothingMs = set.paceSmoothingMs,
                chartMaxPoints = set.chartMaxPoints,
                defaultWeightKg = set.defaultWeightKg.toDouble(),
                outOfRangeFixRatio = set.outOfRangeFixRatio,
                demTimeoutMs = set.demTimeoutMs,
                demSampleSpacingMeters = set.demSampleSpacingMeters.toDouble(),
                demMaxPoints = set.demMaxPoints,
                metVersion = set.metVersion,
                cardSizePx = listOf(set.cardSizePx.width, set.cardSizePx.height),
            )
    }
}
