package com.learnrun.core.domain.interval

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.errorOrNull
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T002: 초안 값이 research 3~9·14절 표와 같고 검증을 통과한다.
class IntervalRuleConfigTest {
    private val config = IntervalRuleConfig.DEFAULT

    @Test
    fun `기본 구성은 워밍업 5분, 1분+2분 6회, 쿨다운 3분, 총 26분이다`() {
        assertEquals("interval-1", config.ruleVersion)
        assertEquals(300_000L, config.warmupMs)
        assertEquals(60_000L, config.fastMs)
        assertEquals(120_000L, config.recoveryMs)
        assertEquals(6, config.repetitions)
        assertEquals(180_000L, config.cooldownMs)
        assertEquals(12, config.plannedWorkSegments)
        assertEquals(26L * 60_000, config.totalPlannedMs)
    }

    @Test
    fun `판정과 조정 초안 값`() {
        assertEquals(30, config.fastPaceOffsetSecPerKm)
        assertEquals(180, config.fastPaceFloorSecPerKm)
        assertEquals(10_000L, config.preAnnounceMs)
        assertEquals(0.70, config.passRatio)
        assertEquals(0.5, config.completionRatio)
        assertEquals(0.5, config.excludedLimitRatio)
        assertEquals(0.5, config.minJudgedRatio)
        assertEquals(20, config.fatiguePaceOffsetSecPerKm)
        assertEquals(2, config.maxAdjustments)
        assertEquals(0.80..0.90, config.fastHeartRateZone)
        assertEquals(0.60..0.70, config.recoveryHeartRateZone)
    }

    @Test
    fun `기본 값은 검증을 통과한다`() {
        assertTrue(config.validate() is DomainResult.Success)
    }

    @Test
    fun `예고가 가장 짧은 구간보다 길면 거절한다`() {
        val error = config.copy(preAnnounceMs = 60_000).validate().errorOrNull()

        assertEquals(DomainError.Validation(ValidationCodes.OUT_OF_RANGE, "preAnnounceMs"), error)
    }

    @Test
    fun `심박 구간 비율이 뒤집히면 거절한다`() {
        val error = config.copy(recoveryHeartRateZone = 0.7..0.6).validate().errorOrNull()

        assertEquals(DomainError.Validation(ValidationCodes.OUT_OF_RANGE, "recoveryHeartRateZone"), error)
    }
}
