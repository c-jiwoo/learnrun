package com.learnrun.core.domain.watch

import com.learnrun.core.domain.interval.HeartRateBasis
import com.learnrun.core.domain.model.run.HeartRateSample
import com.learnrun.core.domain.model.run.HeartRateSource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.Instant

class HeartRatePolicyTest {
    @Test
    fun `심박 게이지는 최대 심박 비율이고 초과 값은 100퍼센트로 제한한다`() {
        assertEquals(0.75f, HeartRatePolicy.gaugeProgress(150, 200))
        assertEquals(1f, HeartRatePolicy.gaugeProgress(200, 200))
        assertEquals(1f, HeartRatePolicy.gaugeProgress(210, 200))
    }

    @Test
    fun `심박이나 최대값이 없거나 신뢰 못 하면 게이지도 없다`() {
        assertNull(HeartRatePolicy.gaugeProgress(null, 200))
        assertNull(HeartRatePolicy.gaugeProgress(150, null))
        assertNull(HeartRatePolicy.gaugeProgress(150, 0))
        assertNull(HeartRatePolicy.gaugeProgress(150, -1))
        assertNull(HeartRatePolicy.gaugeProgress(0, 200))
        assertNull(HeartRatePolicy.gaugeProgress(250, 200))
        assertNull(HeartRatePolicy.gaugeProgress(150, 200, sensorTrusted = false))
    }

    private val second = 1_000_000_000L

    @Test
    fun `저장 심박은 정확히 10초면 정상이고 초과하면 안내하며 보충 뒤 다시 판단한다`() {
        fun sample(
            seconds: Long,
            nanos: Long = 0,
        ) = HeartRateSample(
            seconds.toInt(),
            Instant.EPOCH.plusSeconds(seconds).plusNanos(nanos),
            150,
            true,
            HeartRateSource.WATCH_LIVE,
        )
        assertFalse(HeartRatePolicy.hasSparseSamples(emptyList()))
        assertFalse(HeartRatePolicy.hasSparseSamples(listOf(sample(0))))
        assertFalse(HeartRatePolicy.hasSparseSamples(listOf(sample(10), sample(0), sample(10))))
        val sparse = listOf(sample(0), sample(10, 1))
        assertTrue(HeartRatePolicy.hasSparseSamples(sparse))
        assertFalse(HeartRatePolicy.hasSparseSamples(sparse + sample(5)))
    }

    @Nested
    inner class Trust {
        @Test
        fun `30~230bpm 안이고 센서가 믿을 만하면 신뢰한다`() {
            assertTrue(HeartRatePolicy.isTrusted(30))
            assertTrue(HeartRatePolicy.isTrusted(150))
            assertTrue(HeartRatePolicy.isTrusted(230))
        }

        @Test
        fun `30 미만이나 230 초과는 신뢰하지 않는다`() {
            assertFalse(HeartRatePolicy.isTrusted(0))
            assertFalse(HeartRatePolicy.isTrusted(29))
            assertFalse(HeartRatePolicy.isTrusted(231))
            assertFalse(HeartRatePolicy.isTrusted(250))
        }

        @Test
        fun `범위 안이어도 센서가 신뢰 못 함으로 표시하면 신뢰하지 않는다`() {
            assertFalse(HeartRatePolicy.isTrusted(120, sensorTrusted = false))
        }

        @Test
        fun `심박이 없으면 센서 표시만 따른다`() {
            assertTrue(HeartRatePolicy.isTrusted(null))
            assertFalse(HeartRatePolicy.isTrusted(null, sensorTrusted = false))
        }
    }

    @Nested
    inner class MaxHeartRate {
        @Test
        fun `생년이 있으면 220에서 나이를 뺀다`() {
            assertEquals(HeartRateBasis(190, estimated = false), HeartRatePolicy.maxHeartRate(birthYear = 1996, currentYear = 2026))
        }

        @Test
        fun `생년이 없으면 190이고 추정으로 표시한다`() {
            assertEquals(HeartRateBasis(190, estimated = true), HeartRatePolicy.maxHeartRate(birthYear = null, currentYear = 2026))
        }

        @Test
        fun `생년이 올해보다 늦으면 잘못된 값이라 기본값을 쓴다`() {
            assertEquals(HeartRateBasis(190, estimated = true), HeartRatePolicy.maxHeartRate(birthYear = 2030, currentYear = 2026))
        }
    }

    @Nested
    inner class Zones {
        private val basis = HeartRateBasis(200, estimated = false)

        @Test
        fun `최대 심박 대비 비율로 구간을 정하고 하한은 그 구간에 넣는다`() {
            assertNull(HeartRatePolicy.zoneOf(99, basis))
            assertEquals(HeartRateZone.Z1, HeartRatePolicy.zoneOf(100, basis))
            assertEquals(HeartRateZone.Z1, HeartRatePolicy.zoneOf(119, basis))
            assertEquals(HeartRateZone.Z2, HeartRatePolicy.zoneOf(120, basis))
            assertEquals(HeartRateZone.Z3, HeartRatePolicy.zoneOf(140, basis))
            assertEquals(HeartRateZone.Z4, HeartRatePolicy.zoneOf(160, basis))
            assertEquals(HeartRateZone.Z5, HeartRatePolicy.zoneOf(180, basis))
            assertEquals(HeartRateZone.Z5, HeartRatePolicy.zoneOf(215, basis))
        }

        @Test
        fun `구간 경계는 bpm 범위로도 준다`() {
            assertEquals(100..119, HeartRatePolicy.bounds(HeartRateZone.Z1, basis))
            assertEquals(160..179, HeartRatePolicy.bounds(HeartRateZone.Z4, basis))
            assertEquals(180..Int.MAX_VALUE, HeartRatePolicy.bounds(HeartRateZone.Z5, basis))
        }
    }

    @Nested
    inner class SparseSamples {
        @Test
        fun `인접 샘플 간격이 10초를 넘는 구간만 끊김으로 본다`() {
            val samples = listOf(0L, 5 * second, 15 * second, 26 * second, 30 * second)

            assertEquals(listOf(15 * second..26 * second), HeartRatePolicy.sparseGaps(samples))
        }

        @Test
        fun `순서가 섞여 들어와도 시각 순으로 본다`() {
            val samples = listOf(30 * second, 0L, 12 * second)

            assertEquals(listOf(0L..12 * second, 12 * second..30 * second), HeartRatePolicy.sparseGaps(samples))
        }

        @Test
        fun `샘플이 하나 이하면 끊김이 없다`() {
            assertEquals(emptyList<LongRange>(), HeartRatePolicy.sparseGaps(listOf(5 * second)))
        }
    }
}
