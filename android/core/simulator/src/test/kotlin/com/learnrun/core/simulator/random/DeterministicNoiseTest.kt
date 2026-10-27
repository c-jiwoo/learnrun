package com.learnrun.core.simulator.random

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.security.MessageDigest
import kotlin.math.hypot

// T021: simulator-1 GPS 오차 난수. 규약대로 계산하고, 같은 index는 누락 여부와 무관하게 같은 값이며, 반경이 지정 오차 이하다.
class DeterministicNoiseTest {
    @Test
    fun `seed·channel·index·component 문자열 digest 앞 32bit를 2^32로 나눈다`() {
        val digest = MessageDigest.getInstance("SHA-256").digest("42|gps|7|east".toByteArray(Charsets.UTF_8))
        val expected =
            java.nio.ByteBuffer
                .wrap(digest, 0, 4)
                .int
                .toUInt()
                .toDouble() / 4_294_967_296.0

        assertEquals(expected, DeterministicNoise.unit(42, "gps", 7, "east"))
    }

    @Test
    fun `음수 seed도 십진 표기 그대로 쓴다`() {
        val digest = MessageDigest.getInstance("SHA-256").digest("-9|gps|0|north".toByteArray(Charsets.UTF_8))
        val expected =
            java.nio.ByteBuffer
                .wrap(digest, 0, 4)
                .int
                .toUInt()
                .toDouble() / 4_294_967_296.0

        assertEquals(expected, DeterministicNoise.unit(-9, "gps", 0, "north"))
    }

    @Test
    fun `같은 index는 앞 샘플이 빠져도 같은 값이다`() {
        val continuous = (0L..20L).map { DeterministicNoise.gpsOffsetMeters(1, it, 8.0) }
        // 3~9번이 GPS 끊김으로 빠진 실행도 나머지 index의 값은 같다.
        val withGap = (0L..20L).filter { it !in 3L..9L }.associateWith { DeterministicNoise.gpsOffsetMeters(1, it, 8.0) }

        withGap.forEach { (index, offset) -> assertEquals(continuous[index.toInt()], offset) }
    }

    @Test
    fun `seed가 다르면 다른 값이다`() {
        assertNotEquals(DeterministicNoise.gpsOffsetMeters(1, 0, 8.0), DeterministicNoise.gpsOffsetMeters(2, 0, 8.0))
    }

    @Test
    fun `오차 반경은 지정한 크기를 넘지 않고 0이면 오차도 0이다`() {
        (0L until 5_000L).forEach { index ->
            val offset = DeterministicNoise.gpsOffsetMeters(123, index, 5.0)
            assertTrue(hypot(offset.eastMeters, offset.northMeters) <= 5.0, "index $index: $offset")
        }
        assertEquals(DeterministicNoise.Offset.ZERO, DeterministicNoise.gpsOffsetMeters(123, 0, 0.0))
    }

    @Test
    fun `값은 0 이상 1 미만이고 고르게 퍼진다`() {
        val values = (0L until 10_000L).map { DeterministicNoise.unit(7, "gps", it, "east") }

        assertTrue(values.all { it >= 0.0 && it < 1.0 })
        assertEquals(0.5, values.average(), 0.02)
    }
}
