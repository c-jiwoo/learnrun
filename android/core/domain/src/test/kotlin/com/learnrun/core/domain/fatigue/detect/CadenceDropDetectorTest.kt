package com.learnrun.core.domain.fatigue.detect

import com.learnrun.core.domain.fatigue.detect.DetectorFixtures.baseline
import com.learnrun.core.domain.fatigue.detect.DetectorFixtures.tick
import com.learnrun.core.domain.fatigue.detect.DetectorFixtures.window
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CadenceDropDetectorTest {
    private val detector = CadenceDropDetector()

    @Test
    fun `케이던스 5% 이상 하락과 페이스 10% 이상 저하가 함께면 참이다`() {
        val result = detector.evaluate(tick(listOf(window(15, pace = 396.0, cadence = 163.4))))!!

        assertTrue(result.condition)
        assertEquals(listOf(FatigueCauses.CADENCE_DROP, FatigueCauses.PACE_SLOWDOWN), result.causes)
        assertEquals(172.0, result.evidence.getValue("baselineCadenceSpm"))
        assertEquals(163.4, result.evidence.getValue("cadenceAtDetectSpm"))
        assertEquals(0.95, result.evidence.getValue("cadenceRatio"), 1e-9)
        assertEquals(360.0, result.evidence.getValue("baselineGapPaceSecPerKm"))
        assertEquals(396.0, result.evidence.getValue("gapPaceAtDetectSecPerKm"))
        assertEquals(1.10, result.evidence.getValue("paceRatio"), 1e-9)
        assertEquals(1.0, result.evidence.getValue("gapAvailable"))
        assertEquals(120_000L, result.requiredMs)
    }

    @Test
    fun `둘 중 하나만 맞으면 거짓이다`() {
        assertFalse(detector.evaluate(tick(listOf(window(15, pace = 396.0, cadence = 170.0))))!!.condition)
        assertFalse(detector.evaluate(tick(listOf(window(15, pace = 380.0, cadence = 150.0))))!!.condition)
    }

    @Test
    fun `이번 창에 케이던스가 없으면 페이스 저하만 보고 원인에 케이던스를 넣지 않는다`() {
        val result = detector.evaluate(tick(listOf(window(15, pace = 400.0, cadence = null))))!!

        assertTrue(result.condition)
        assertEquals(listOf(FatigueCauses.PACE_SLOWDOWN), result.causes)
        assertFalse("cadenceRatio" in result.evidence)
    }

    @Test
    fun `권한 거절로 기준 케이던스가 없어도 페이스 저하만 본다`() {
        val result = detector.evaluate(tick(listOf(window(15, pace = 400.0, cadence = null)), baseline(cadence = null)))!!

        assertTrue(result.condition)
        assertEquals(listOf(FatigueCauses.PACE_SLOWDOWN), result.causes)
    }

    @Test
    fun `GAP이 없는 창은 원 페이스로 보고 지속 시간이 2배다`() {
        val result = detector.evaluate(tick(listOf(window(15, pace = 400.0, cadence = 160.0, gap = false))))!!

        assertTrue(result.condition)
        assertEquals(0.0, result.evidence.getValue("gapAvailable"))
        assertEquals(240_000L, result.requiredMs)
    }

    @Test
    fun `민감 기준이면 지속 시간이 절반이다`() {
        val result = detector.evaluate(tick(listOf(window(15, pace = 400.0, cadence = 160.0)), sensitive = true))!!

        assertEquals(60_000L, result.requiredMs)
    }

    @Test
    fun `페이스가 없는 창은 판정하지 않는다`() {
        assertNull(detector.evaluate(tick(listOf(window(15, pace = null)))))
    }
}
