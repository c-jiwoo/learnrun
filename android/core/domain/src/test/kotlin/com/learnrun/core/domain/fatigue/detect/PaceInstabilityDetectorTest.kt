package com.learnrun.core.domain.fatigue.detect

import com.learnrun.core.domain.fatigue.detect.DetectorFixtures.baseline
import com.learnrun.core.domain.fatigue.detect.DetectorFixtures.tick
import com.learnrun.core.domain.fatigue.detect.DetectorFixtures.window
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PaceInstabilityDetectorTest {
    private val detector = PaceInstabilityDetector()

    private fun paces(vararg values: Double?) = values.mapIndexed { i, pace -> window(20 + i, pace) }

    @Test
    fun `최근 3분 변동 폭이 기준의 2배 이상이고 오르내리면 참이다`() {
        val result = detector.evaluate(tick(paces(348.5, 371.5, 348.5), baseline(range = 10.0)))!!

        assertTrue(result.condition)
        assertEquals(listOf(FatigueCauses.PACE_UNSTABLE), result.causes)
        assertEquals(10.0, result.evidence.getValue("baselinePaceRangeSecPerKm"))
        assertEquals(23.0, result.evidence.getValue("recentPaceRangeSecPerKm"), 1e-9)
        assertEquals(2.3, result.evidence.getValue("rangeRatio"), 1e-9)
    }

    @Test
    fun `변동 폭이 기준의 2배보다 작으면 거짓이다`() {
        assertFalse(detector.evaluate(tick(paces(352.0, 370.0, 352.0), baseline(range = 10.0)))!!.condition)
    }

    @Test
    fun `기준 변동 폭이 5초보다 작으면 5초로 본다`() {
        val result = detector.evaluate(tick(paces(355.0, 364.0, 355.0), baseline(range = 0.0)))!!

        assertEquals(5.0, result.evidence.getValue("baselinePaceRangeSecPerKm"))
        assertFalse(result.condition)
        assertTrue(detector.evaluate(tick(paces(354.0, 366.0, 354.0), baseline(range = 0.0)))!!.condition)
    }

    @Test
    fun `한 방향으로만 바뀐 3분은 페이스 저하라 흔들림이 아니다`() {
        // 15분부터 한 번 느려진 달리기(US1-1)의 창들. 폭은 크지만 오르내리지 않는다.
        assertFalse(detector.evaluate(tick(paces(360.0, 360.0, 403.0)))!!.condition)
        assertFalse(detector.evaluate(tick(paces(360.0, 403.0, 403.0)))!!.condition)
        assertFalse(detector.evaluate(tick(paces(360.0, 403.0, 401.0)))!!.condition)
    }

    @Test
    fun `창이 3개보다 적거나 페이스가 없는 창이 있으면 판정하지 않는다`() {
        assertNull(detector.evaluate(tick(paces(348.5, 371.5))))
        assertNull(detector.evaluate(tick(paces(348.5, null, 348.5))))
    }

    @Test
    fun `GAP이 없는 창이 있으면 지속 시간이 2배다`() {
        val windows = listOf(window(20, 348.5), window(21, 371.5, gap = false), window(22, 348.5))

        assertEquals(240_000L, detector.evaluate(tick(windows, baseline(range = 10.0)))!!.requiredMs)
    }
}
