package com.learnrun.core.domain.report

/**
 * 009 판정 기준 세트(research 13절). 기본값은 shared/rules/report-rules.json에서 빌드 때 만든 [GeneratedReportRules]다.
 * 값을 바꾸려면 JSON을 고치고 [version]을 올린다. 필드 이름은 JSON 키와 같다(중첩 키는 [VariationBands]·[CardSize]).
 * 테스트는 생성자에 다른 값을 넣어 경계를 본다.
 */
data class ReportRuleSet(
    val version: String = GeneratedReportRules.VERSION,
    // 범위 안 시간 비율이 이 값 이상이면 통과
    val passRatio: Double = GeneratedReportRules.PASS_RATIO,
    // 판정 창 규칙(FR-001·FR-003): 출발 구간, 범위 안을 셀 이동 평균 창 수와 느린 쪽 여유, 깊이 가드 창 수와 여유
    val judgeStartExcludeMs: Long = GeneratedReportRules.JUDGE_START_EXCLUDE_MS,
    val judgeSmoothingWindows: Int = GeneratedReportRules.JUDGE_SMOOTHING_WINDOWS,
    val judgeSlowToleranceSecPerKm: Int = GeneratedReportRules.JUDGE_SLOW_TOLERANCE_SEC_PER_KM,
    val collapseWindows: Int = GeneratedReportRules.COLLAPSE_WINDOWS,
    val collapseMarginSecPerKm: Int = GeneratedReportRules.COLLAPSE_MARGIN_SEC_PER_KM,
    // "빨랐어요" 고칠 점은 긴 이동 평균이 빠른 쪽 경계보다 이만큼 더 빠른 시간만 센다
    val fastHintMarginSecPerKm: Int = GeneratedReportRules.FAST_HINT_MARGIN_SEC_PER_KM,
    // 기록 줄이기(RECORD 축) 기록 도전은 목표 기록 이하여야 통과(FR-035 초안)
    val recordChallengeRequiresTargetTime: Boolean = GeneratedReportRules.RECORD_CHALLENGE_REQUIRES_TARGET_TIME,
    // 1km GAP 구간 변동계수가 이 값 이상이면 "구간 차이가 컸어요"
    val largeVariationCv: Double = GeneratedReportRules.LARGE_VARIATION_CV,
    val variationBands: VariationBands = VariationBands(),
    // 범위 안 비율이 이 값 이상이면 기록 도전 추천
    val challengeRecommendRatio: Double = GeneratedReportRules.CHALLENGE_RECOMMEND_RATIO,
    // 체감 강도·체크인 피로가 이 값 이상이면 기록 도전 추천을 억제한다
    val suppressRpeMin: Int = GeneratedReportRules.SUPPRESS_RPE_MIN,
    val suppressCheckInFatigueMin: Int = GeneratedReportRules.SUPPRESS_CHECK_IN_FATIGUE_MIN,
    // 짧은 기록 기준. 둘 중 하나라도 못 채우면 짧은 기록이다
    val minDistanceMeters: Int = GeneratedReportRules.MIN_DISTANCE_METERS,
    val minMovingMs: Long = GeneratedReportRules.MIN_MOVING_MS,
    // 페이스 그래프 평활 창과 최대 점 수
    val paceSmoothingMs: Long = GeneratedReportRules.PACE_SMOOTHING_MS,
    val chartMaxPoints: Int = GeneratedReportRules.CHART_MAX_POINTS,
    // 체중이 없을 때 칼로리 계산 체중
    val defaultWeightKg: Int = GeneratedReportRules.DEFAULT_WEIGHT_KG,
    // 범위 밖 시간이 판정 시간의 이 비율 이상이면 빠름·느림 중 긴 쪽을 고칠 점으로 낸다
    val outOfRangeFixRatio: Double = GeneratedReportRules.OUT_OF_RANGE_FIX_RATIO,
    // 서버 고도 조회 제한 시간·표본 간격·최대 점 수
    val demTimeoutMs: Long = GeneratedReportRules.DEM_TIMEOUT_MS,
    val demSampleSpacingMeters: Int = GeneratedReportRules.DEM_SAMPLE_SPACING_METERS,
    val demMaxPoints: Int = GeneratedReportRules.DEM_MAX_POINTS,
    val metVersion: String = GeneratedReportRules.MET_VERSION,
    val cardSizePx: CardSize = CardSize(),
) {
    /** 고름 정도 경계. [evenBelowCv] 미만은 고르게, [unevenFromCv] 이상은 들쭉날쭉, 그 사이는 보통이다. */
    data class VariationBands(
        val evenBelowCv: Double = GeneratedReportRules.VARIATION_BANDS_EVEN_BELOW_CV,
        val unevenFromCv: Double = GeneratedReportRules.VARIATION_BANDS_UNEVEN_FROM_CV,
    )

    /** "오늘의 한 장" 기록 카드 PNG 크기(px). */
    data class CardSize(
        val width: Int = GeneratedReportRules.CARD_SIZE_PX_WIDTH,
        val height: Int = GeneratedReportRules.CARD_SIZE_PX_HEIGHT,
    )

    companion object {
        const val VERSION: String = GeneratedReportRules.VERSION

        /** report-rules.json 값 그대로인 기준 세트. */
        val Default: ReportRuleSet = ReportRuleSet()
    }
}
