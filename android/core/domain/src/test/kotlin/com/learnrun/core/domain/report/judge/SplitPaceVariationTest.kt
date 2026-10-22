package com.learnrun.core.domain.report.judge

import com.learnrun.core.domain.model.run.Split
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.sqrt

// T019: 1km GAP 구간 페이스 변동계수(research 3절, data-model 1절).
class SplitPaceVariationTest {
    private val variation = SplitPaceVariation()

    private fun split(
        index: Int,
        pace: Double?,
        distance: Double = 1_000.0,
    ) = Split(index, distance, ((pace ?: 0.0) * distance).toLong(), pace)

    @Test
    fun `모표준편차를 평균으로 나눈다`() {
        val cv = variation.cv(listOf(split(0, 300.0), split(1, 330.0), split(2, 360.0)))

        // 평균 330, 모분산 (900 + 0 + 900) / 3 = 600
        assertEquals(sqrt(600.0) / 330.0, cv!!, 1e-12)
    }

    @Test
    fun `1km를 못 채운 구간과 페이스가 없는 구간은 뺀다`() {
        val cv =
            variation.cv(
                listOf(
                    split(0, 300.0),
                    split(1, null),
                    split(2, 360.0),
                    split(3, 900.0, distance = 420.0),
                ),
            )

        // 300, 360만 남는다. 평균 330, 모표준편차 30
        assertEquals(30.0 / 330.0, cv!!, 1e-12)
    }

    @Test
    fun `남은 구간이 2개 미만이면 null이다`() {
        assertNull(variation.cv(emptyList()))
        assertNull(variation.cv(listOf(split(0, 300.0))))
        assertNull(variation.cv(listOf(split(0, 300.0), split(1, null), split(2, 400.0, distance = 999.0))))
    }

    @Test
    fun `GAP 구간이 있으면 GAP 구간으로, 없으면 원 구간으로 계산한다`() {
        val gap = listOf(split(0, 300.0), split(1, 300.0))
        val raw = listOf(split(0, 300.0), split(1, 360.0))

        assertEquals(0.0, variation.evaluate(gapSplits = gap, splits = raw)!!.cv, 1e-12)
        assertEquals(30.0 / 330.0, variation.evaluate(gapSplits = emptyList(), splits = raw)!!.cv, 1e-12)
        assertNull(variation.evaluate(gapSplits = emptyList(), splits = listOf(split(0, 300.0))))
    }

    @Test
    fun `고름 정도는 4% 미만 고름, 4~8% 보통, 8% 이상 들쭉날쭉이다`() {
        assertEquals(SplitPaceEvenness.EVEN, variation.evenness(0.0))
        assertEquals(SplitPaceEvenness.EVEN, variation.evenness(0.0399))
        assertEquals(SplitPaceEvenness.MODERATE, variation.evenness(0.04))
        assertEquals(SplitPaceEvenness.MODERATE, variation.evenness(0.0799))
        assertEquals(SplitPaceEvenness.UNEVEN, variation.evenness(0.08))
        assertEquals(SplitPaceEvenness.UNEVEN, variation.evenness(0.3))
    }

    @Test
    fun `변동계수 8% 이상이면 큰 변동 폭이다`() {
        // 평균 100, 모표준편차 8 → 정확히 0.08
        val at = variation.evaluate(gapSplits = listOf(split(0, 92.0), split(1, 108.0)), splits = emptyList())!!
        assertEquals(0.08, at.cv, 1e-12)
        assertTrue(at.large)
        assertEquals(SplitPaceEvenness.UNEVEN, at.evenness)

        val below = variation.evaluate(gapSplits = listOf(split(0, 93.0), split(1, 107.0)), splits = emptyList())!!
        assertFalse(below.large)
        assertEquals(SplitPaceEvenness.MODERATE, below.evenness)
    }

    @Test
    fun `경계 값은 생성자로 바꿀 수 있다`() {
        val custom = SplitPaceVariation(SplitPaceVariationRules(evenBelowCv = 0.02, unevenFromCv = 0.05, largeVariationCv = 0.05))

        assertEquals(SplitPaceEvenness.MODERATE, custom.evenness(0.03))
        assertEquals(SplitPaceEvenness.UNEVEN, custom.evenness(0.05))
    }
}
