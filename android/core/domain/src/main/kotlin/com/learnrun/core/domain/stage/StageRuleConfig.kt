package com.learnrun.core.domain.stage

import kotlin.math.pow

/**
 * 004 FR-007·008·010·014·036·040과 research §10·§17의 초안 값. 바꾸면 [ruleVersion]도 올린다.
 * 연구는 적용 한계의 근거이며, 아래 수치는 검증된 운동 처방이 아닌 제품 규칙이다.
 */
data class StageRuleConfig(
    val ruleVersion: String = RULE_VERSION,
    // stage-1.0.0 사다리 계산 전용 고정 폭 증가분. 시간 +2분, 거리 +0.3km, 기록 -1분.
    // stage-2.0.0 여정은 쓰지 않고, 저장된 stage-1.0.0 사다리를 그 규칙대로 다시 계산할 때만 읽는다.
    val durationStepMs: Long = 120_000L,
    val distanceStepMeters: Long = 300L,
    val recordStepMs: Long = 60_000L,
    // FR-010: 시간 1~240분, 거리 100m~42.195km, 기록 최저 1초.
    val minDurationMs: Long = 60_000L,
    val maxDurationMs: Long = 14_400_000L,
    val minDistanceMeters: Double = 100.0,
    val maxDistanceMeters: Double = 42_195.0,
    val minRecordMs: Long = 1_000L,
    // 전체 단계 번호가 아니라 사다리(여정) 하나의 단계 수 상한이다.
    val maxStagesPerLadder: Int = 30,
    // stage-1.0.0 재측정 교체 페이스 중심의 양쪽 폭. 단위는 초/km다.
    val replacementPaceHalfWidthSecPerKm: Double = 15.0,
    // research §10: 페이스 중심을 다시 잡을 때 빠른 쪽 하한. fast가 0 이하가 되면 이 값으로 자른다.
    val recordPaceFloorSecPerKm: Double = 1.0,
    // FR-014: 도달 주부터 3주가 지난 네 번째 주에 낮은 단계를 제안할 수 있다.
    val lowerStageSuggestionWeeks: Int = 3,
    // FR-008: 측정 근거 1단계는 시간 고정 예상 거리 × 0.9, 거리 고정 예상 기록 ÷ 0.9.
    val firstStageRatio: Double = 0.9,
    // FR-042·002 FR-028: 체중 줄이기나 고정 시간이 비어 있는 시간 고정 프로필은 30분 고정으로 본다.
    val defaultFixedDurationMs: Long = 1_800_000L,
    // 서버 StageRuleValidator와 같이 고정 거리가 비어 있는 거리 고정 프로필은 5km 고정으로 본다(여정 프로필 값 비교·식별자용).
    val defaultFixedDistanceMeters: Double = 5_000.0,
    // FR-036: 1단계 목표 페이스가 1km당 8분 30초보다 느리면 버티기 여정으로 시작한다.
    val walkingPaceThresholdSecPerKm: Double = 510.0,
    // FR-007: k번째 칸 = 첫 칸 × q^(k−1). 30단계면 첫 칸이 마지막 칸의 3배다.
    val gapDecayRatio: Double = (1.0 / 3.0).pow(1.0 / 29.0),
    // FR-007 버티기: 칸은 직전 값에 대한 비율. 첫 칸 ≤ 10%, 모든 칸 ≥ 1%이고 15초·30m 이상.
    val holdFirstGapMaxRatio: Double = 0.10,
    val holdGapMinRatio: Double = 0.01,
    val holdGapMinDurationMs: Long = 15_000L,
    val holdGapMinDistanceMeters: Double = 30.0,
    // FR-007 늘리기·줄이기: 칸은 VDOT 점수 차이. 첫 칸 ≤ 1.0점, 모든 칸 ≥ 0.3점. 최종 목표가 없으면 첫 칸 = 1.0점.
    val vdotFirstGapMax: Double = 1.0,
    val vdotGapMin: Double = 0.3,
    // FR-007 반올림 단위: 늘리기·버티기 거리 10m 내림, 줄이기 기록 1초 올림, 버티기 시간 1초 내림.
    val distanceRoundingMeters: Double = 10.0,
    val timeRoundingMs: Long = 1_000L,
    // FR-007: 단계별 목표 페이스 범위는 중심 ± 15초/km(003과 같은 초안 값).
    val paceHalfWidthSecPerKm: Double = 15.0,
    // FR-010·research §17: 성별 구분 없이 남자 세계 기록 6종목. 기록이 바뀌면 서버 표와 함께 고치고 ruleVersion을 올린다.
    val worldRecords: List<WorldRecord> = DEFAULT_WORLD_RECORDS,
    // FR-010: 30단계로 닿지 못할 때 보여 주는 중간 목표 이정표.
    val intermediateDurationMilestonesMs: List<Long> = DEFAULT_DURATION_MILESTONES_MS,
    val intermediateDistanceMilestonesMeters: List<Double> = DEFAULT_DISTANCE_MILESTONES_METERS,
    // FR-040: 마지막 러닝 종료로부터 14일을 넘기면(14일 정각은 아님) 긴 휴식으로 본다.
    val longBreakDays: Long = 14L,
    // research §13: VDOT·칸 계산의 부동소수 비교 허용 오차.
    val tolerance: Double = 1e-9,
) {
    companion object {
        const val RULE_VERSION = "stage-2.0.0"

        // 저장된 고정 폭 사다리의 규칙 버전. 새 여정은 이 버전으로 만들지 않는다.
        const val LEGACY_RULE_VERSION = "stage-1.0.0"

        val DEFAULT_WORLD_RECORDS: List<WorldRecord> =
            listOf(
                WorldRecord(distanceMeters = 1_500.0, recordMs = 206_000L),
                WorldRecord(distanceMeters = 3_000.0, recordMs = 437_550L),
                WorldRecord(distanceMeters = 5_000.0, recordMs = 755_360L),
                WorldRecord(distanceMeters = 10_000.0, recordMs = 1_571_000L),
                WorldRecord(distanceMeters = 21_097.5, recordMs = 3_402_000L),
                WorldRecord(distanceMeters = 42_195.0, recordMs = 7_235_000L),
            )

        val DEFAULT_DURATION_MILESTONES_MS: List<Long> =
            listOf(5L, 10L, 20L, 30L, 45L, 60L, 90L, 120L).map { it * 60_000L }

        val DEFAULT_DISTANCE_MILESTONES_METERS: List<Double> =
            listOf(2_000.0, 3_000.0, 5_000.0, 10_000.0, 15_000.0, 21_097.5, 30_000.0, 42_195.0)

        val DEFAULT = StageRuleConfig()
    }
}

/** research §17 세계 기록표의 한 줄. 거리는 미터, 기록은 밀리초다. */
data class WorldRecord(
    val distanceMeters: Double,
    val recordMs: Long,
)
