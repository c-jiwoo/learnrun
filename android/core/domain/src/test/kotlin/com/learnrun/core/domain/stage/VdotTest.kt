package com.learnrun.core.domain.stage

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import kotlin.math.ceil
import kotlin.math.floor

/** 004 T100: T104 구현 전에 Daniels–Gilbert VDOT와 이분법 역산(research §13, FR-008)을 고정한다. */
class VdotTest {
    private val tolerance = StageRuleConfig.DEFAULT.tolerance

    @Test
    fun `3km를 20분에 달리면 VDOT 26점 32다`() {
        assertEquals(26.32, Vdot.of(distanceMeters = 3_000.0, durationMs = 1_200_000.0), 0.005)
    }

    @Test
    fun `3km 20분의 30분 예상 거리는 4414점 97m이고 0점 9를 곱해 10m 내리면 3점 97km다`() {
        val vdot = Vdot.of(3_000.0, 1_200_000.0)
        val predicted = Vdot.distanceMeters(vdot, durationMs = 1_800_000.0)

        // research §13의 4.42km는 4.41km의 오기다. Daniels–Gilbert 식 그대로 풀면 4414.9726m이고 서버도 같은 값을 쓴다.
        assertEquals(4_414.9726, predicted, 1e-3)
        assertEquals(3_970.0, floor(predicted * 0.9 / 10.0) * 10.0)
    }

    @Test
    fun `4km 26분의 10km 예상 기록은 1초 올림으로 68분 23초다`() {
        val vdot = Vdot.of(4_000.0, 1_560_000.0)
        val predictedMs = Vdot.durationMs(vdot, distanceMeters = 10_000.0)

        assertEquals(4_103_000.0, ceil(predictedMs / 1_000.0) * 1_000.0)
        assertEquals(4_559_000.0, ceil(predictedMs / 0.9 / 1_000.0) * 1_000.0)
    }

    @Test
    fun `3점 97km를 30분에 달리면 VDOT 22점 95다`() {
        assertEquals(22.95, Vdot.of(3_970.0, 1_800_000.0), 0.005)
    }

    @TestFactory
    fun `VDOT와 시간으로 구한 거리를 다시 VDOT로 바꾸면 허용 오차 안에서 같다`(): List<DynamicTest> =
        listOf(
            20.0 to 600_000.0,
            26.315995876338047 to 1_800_000.0,
            40.0 to 3_600_000.0,
            60.0 to 7_200_000.0,
            85.0 to 180_000.0,
        ).map { (vdot, durationMs) ->
            DynamicTest.dynamicTest("VDOT $vdot, ${durationMs.toLong()}ms") {
                val distance = Vdot.distanceMeters(vdot, durationMs)

                assertTrue(distance > 0.0)
                assertEquals(vdot, Vdot.of(distance, durationMs), tolerance)
            }
        }

    @TestFactory
    fun `VDOT와 거리로 구한 시간을 다시 VDOT로 바꾸면 허용 오차 안에서 같다`(): List<DynamicTest> =
        listOf(
            20.0 to 3_000.0,
            27.617540209538248 to 10_000.0,
            45.0 to 21_097.5,
            60.0 to 42_195.0,
            85.0 to 1_500.0,
        ).map { (vdot, distanceMeters) ->
            DynamicTest.dynamicTest("VDOT $vdot, ${distanceMeters}m") {
                val durationMs = Vdot.durationMs(vdot, distanceMeters)

                assertTrue(durationMs > 0.0)
                assertEquals(vdot, Vdot.of(distanceMeters, durationMs), tolerance)
            }
        }

    @Test
    fun `측정 기록에서 거리와 시간으로 돌아오는 왕복도 원래 값과 맞는다`() {
        val vdot = Vdot.of(3_000.0, 1_200_000.0)

        assertEquals(3_000.0, Vdot.distanceMeters(vdot, 1_200_000.0), 1e-6)
        assertEquals(1_200_000.0, Vdot.durationMs(vdot, 3_000.0), 1e-3)
    }

    @Test
    fun `같은 시간에 더 먼 거리와 같은 거리를 더 빨리 달리면 VDOT가 높다`() {
        assertTrue(Vdot.of(4_100.0, 1_800_000.0) > Vdot.of(3_970.0, 1_800_000.0))
        assertTrue(Vdot.of(10_000.0, 4_411_000.0) > Vdot.of(10_000.0, 4_559_000.0))
    }

    @Test
    fun `양수가 아니거나 유한하지 않은 입력은 거절한다`() {
        assertThrows(IllegalArgumentException::class.java) { Vdot.of(0.0, 1_200_000.0) }
        assertThrows(IllegalArgumentException::class.java) { Vdot.of(3_000.0, 0.0) }
        assertThrows(IllegalArgumentException::class.java) { Vdot.of(Double.NaN, 1_200_000.0) }
        assertThrows(IllegalArgumentException::class.java) { Vdot.distanceMeters(0.0, 1_200_000.0) }
        assertThrows(IllegalArgumentException::class.java) { Vdot.distanceMeters(26.0, -1.0) }
        assertThrows(IllegalArgumentException::class.java) { Vdot.durationMs(-1.0, 3_000.0) }
        assertThrows(IllegalArgumentException::class.java) { Vdot.durationMs(26.0, Double.POSITIVE_INFINITY) }
    }
}
