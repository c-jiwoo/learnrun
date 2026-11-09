package com.learnrun.wear.sensor

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 실시간 센서의 선택·중복 제거·세션 초기화를 검증한다. */
class WearSensorSampleSelectorTest {
    private val selector = WearSensorSampleSelector()

    @Test
    fun `최근 직접 심박이 있으면 기존 경로의 심박은 중복 전달하지 않는다`() {
        val directHeart = WearSensorSample(1_000_000_000, 120, null, true)
        assertEquals(listOf(directHeart), selector.select(directHeart, direct = true, nowNanos = 1_000_000_000))
        val healthHeart = WearSensorSample(2_000_000_000, 121, null, true)
        assertTrue(selector.select(healthHeart, direct = false, nowNanos = 2_000_000_000).isEmpty())
    }

    @Test
    fun `직접 심박이 5초를 넘겨 끊기면 기존 경로로 복구한다`() {
        selector.select(WearSensorSample(0, 120, null, true), direct = true, nowNanos = 0)
        val heart = WearSensorSample(5_000_000_001, 121, null, true)
        assertEquals(listOf(heart), selector.select(heart, direct = false, nowNanos = 5_000_000_001))
    }

    @Test
    fun `직접 수신 없이 기존 심박을 받고 역순과 중복은 버린다`() {
        val heart = WearSensorSample(2, 120, null, true)
        assertEquals(listOf(heart), selector.select(heart, direct = false, nowNanos = 2))
        assertTrue(selector.select(heart, direct = true, nowNanos = 2).isEmpty())
        assertTrue(selector.select(heart.copy(elapsedRealtimeNanos = 1), direct = true, nowNanos = 2).isEmpty())
    }

    @Test
    fun `심박 선택은 케이던스 전달을 바꾸지 않는다`() {
        selector.select(WearSensorSample(1, 120, null, true), direct = true, nowNanos = 1)
        val cadence = WearSensorSample(2, null, 150.0, true)
        assertEquals(listOf(cadence), selector.select(cadence, direct = false, nowNanos = 2))
    }

    @Test
    fun `직접 수집 종료 뒤에는 5초 안이어도 Health Services의 새 심박을 받는다`() {
        selector.select(WearSensorSample(1, 120, null, true), direct = true, nowNanos = 1)
        selector.stopDirect()
        val heart = WearSensorSample(2, 121, null, true)
        assertEquals(listOf(heart), selector.select(heart, direct = false, nowNanos = 2))
        assertTrue(selector.select(heart.copy(elapsedRealtimeNanos = 1), direct = false, nowNanos = 2).isEmpty())
    }

    @Test
    fun `새 세션에서는 이전 심박 시각을 지운다`() {
        selector.select(WearSensorSample(100, 120, null, true), direct = true, nowNanos = 100)
        selector.reset()
        val heart = WearSensorSample(1, 121, null, true)
        assertEquals(listOf(heart), selector.select(heart, direct = false, nowNanos = 1))
    }
}
