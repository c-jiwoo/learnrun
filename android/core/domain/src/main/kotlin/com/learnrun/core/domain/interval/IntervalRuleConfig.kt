package com.learnrun.core.domain.interval

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validated

/**
 * 007 인터벌의 초안 값 묶음(research 3~9·14절). 값이 바뀌면 spec 개정 → 이 값 → [ruleVersion] 순서로 고친다.
 * [ruleVersion]은 기록의 `intervalSummary.ruleVersion`에 남는다. 페이스는 sec/km, 비율은 0~1이다.
 */
data class IntervalRuleConfig(
    val ruleVersion: String = RULE_VERSION,
    // FR-002: 워밍업 5분 → (빠르게 1분 + 회복 2분) × 6 → 쿨다운 3분, 총 26분.
    val warmupMs: Long = 5 * MINUTE_MS,
    val fastMs: Long = MINUTE_MS,
    val recoveryMs: Long = 2 * MINUTE_MS,
    val repetitions: Int = 6,
    val cooldownMs: Long = 3 * MINUTE_MS,
    // FR-004: 기본 인터벌 빠른 구간은 스테이지 범위 양쪽을 이만큼 당기고, 빠른 쪽은 하한에서 자른다.
    val fastPaceOffsetSecPerKm: Int = 30,
    val fastPaceFloorSecPerKm: Int = 180,
    // FR-008: 구간 전환 예고 시점.
    val preAnnounceMs: Long = 10_000,
    // FR-016: 빠른 구간 평균이 이 이상이면 통과.
    val passRatio: Double = 0.70,
    // FR-012: 끝난 빠른·회복 구간이 계획 수의 이 비율 이상이면 완료.
    val completionRatio: Double = 0.5,
    // FR-018: 끝난 빠른 구간 중 제외 구간이 이 비율 이상이면 판정 불가.
    val excludedLimitRatio: Double = 0.5,
    // FR-018: 판정 초가 구간 이동 초의 이 비율 미만이면 구간 전체를 판정에서 뺀다.
    val minJudgedRatio: Double = 0.5,
    // FR-024~026: 피로 조정 한 번에 늦추는 폭과 종료 제안 전까지의 조정 횟수.
    val fatiguePaceOffsetSecPerKm: Int = 20,
    val maxAdjustments: Int = 2,
    // FR-005: 최대 심박 대비 심박 구간. 빠른 구간 Z4, 회복 구간 Z2(013 FR-031).
    val fastHeartRateZone: ClosedFloatingPointRange<Double> = 0.80..0.90,
    val recoveryHeartRateZone: ClosedFloatingPointRange<Double> = 0.60..0.70,
    // research 5절: 신뢰 심박 샘플을 다음 샘플까지 유지하는 최대 시간과 심박 비율을 내는 최소 덮인 비율.
    val heartRateHoldMs: Long = 5_000,
    val minHeartRateCoverageRatio: Double = 0.5,
) {
    /** 완료 판정 분모. 계획된 빠른·회복 구간 전체 수다. */
    val plannedWorkSegments: Int get() = repetitions * 2

    val totalPlannedMs: Long get() = warmupMs + (fastMs + recoveryMs) * repetitions + cooldownMs

    fun validate(): DomainResult<IntervalRuleConfig> =
        validated {
            check(ruleVersion.isNotBlank(), "ruleVersion", ValidationCodes.REQUIRED)
            atLeast(warmupMs, 1, "warmupMs")
            atLeast(fastMs, 1, "fastMs")
            atLeast(recoveryMs, 1, "recoveryMs")
            atLeast(repetitions, 1, "repetitions")
            atLeast(cooldownMs, 1, "cooldownMs")
            atLeast(fastPaceOffsetSecPerKm, 0, "fastPaceOffsetSecPerKm")
            atLeast(fastPaceFloorSecPerKm, 1, "fastPaceFloorSecPerKm")
            atLeast(preAnnounceMs, 0, "preAnnounceMs")
            number(passRatio, "passRatio", range = 0.0..1.0)
            number(completionRatio, "completionRatio", range = 0.0..1.0)
            number(excludedLimitRatio, "excludedLimitRatio", range = 0.0..1.0)
            number(minJudgedRatio, "minJudgedRatio", range = 0.0..1.0)
            atLeast(fatiguePaceOffsetSecPerKm, 0, "fatiguePaceOffsetSecPerKm")
            atLeast(maxAdjustments, 0, "maxAdjustments")
            zone(fastHeartRateZone, "fastHeartRateZone")
            zone(recoveryHeartRateZone, "recoveryHeartRateZone")
            atLeast(heartRateHoldMs, 0, "heartRateHoldMs")
            number(minHeartRateCoverageRatio, "minHeartRateCoverageRatio", range = 0.0..1.0)
            // 예고는 가장 짧은 구간 안에서 나와야 한다.
            check(preAnnounceMs < minOf(warmupMs, fastMs, recoveryMs, cooldownMs), "preAnnounceMs", ValidationCodes.OUT_OF_RANGE)
        }

    companion object {
        const val RULE_VERSION = "interval-1"

        val DEFAULT = IntervalRuleConfig()
    }
}

private const val MINUTE_MS = 60_000L

private fun com.learnrun.core.domain.common.Checks.zone(
    zone: ClosedFloatingPointRange<Double>,
    field: String,
) {
    number(zone.start, field, range = 0.0..1.0)
    number(zone.endInclusive, field, range = 0.0..1.0)
    check(zone.start <= zone.endInclusive, field, ValidationCodes.OUT_OF_RANGE)
}
