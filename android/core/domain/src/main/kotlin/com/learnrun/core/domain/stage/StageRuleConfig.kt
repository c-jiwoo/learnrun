package com.learnrun.core.domain.stage

/**
 * 004 FR-007·008·010·014와 research §10의 초안 값. 바꾸면 [ruleVersion]도 올린다.
 * 연구는 적용 한계의 근거이며, 아래 수치는 검증된 운동 처방이 아닌 제품 규칙이다.
 */
data class StageRuleConfig(
    val ruleVersion: String = RULE_VERSION,
    // FR-007: 시간 +2분, 거리 +0.3km. 기록은 아래 양수 크기만큼 목표 시간을 줄인다.
    val durationStepMs: Long = 120_000L,
    val distanceStepMeters: Long = 300L,
    val recordStepMs: Long = 60_000L,
    // FR-010: 시간 1~120분, 거리 100m~42.195km, 기록 최저 1초.
    val minDurationMs: Long = 60_000L,
    val maxDurationMs: Long = 7_200_000L,
    val minDistanceMeters: Double = 100.0,
    val maxDistanceMeters: Double = 42_195.0,
    val minRecordMs: Long = 1_000L,
    // 전체 단계 번호가 아니라 사다리 하나의 단계 수 상한이다.
    val maxStagesPerLadder: Int = 30,
    // FR-008: 교체 페이스 중심의 양쪽 폭. 단위는 초/km다.
    val replacementPaceHalfWidthSecPerKm: Double = 15.0,
    // research §10: 기록 축 페이스를 다시 계산할 때 빠른 쪽 하한.
    val recordPaceFloorSecPerKm: Double = 1.0,
    // FR-014: 도달 주부터 3주가 지난 네 번째 주에 낮은 단계를 제안할 수 있다.
    val lowerStageSuggestionWeeks: Int = 3,
) {
    companion object {
        const val RULE_VERSION = "stage-1.0.0"

        val DEFAULT = StageRuleConfig()
    }
}
