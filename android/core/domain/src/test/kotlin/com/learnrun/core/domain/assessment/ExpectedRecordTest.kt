package com.learnrun.core.domain.assessment

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

// T086: 측정 기록의 VDOT로 목표 거리 예상 기록을 구한다(research R7·R8).
class ExpectedRecordTest {
    @Test
    fun `4km를 26분에 달렸으면 10km 예상 기록은 68분 23초다`() {
        assertEquals((68L * 60 + 23) * 1_000, ExpectedRecord.of(4_000.0, 26L * 60_000, 10_000.0))
    }

    @Test
    fun `예상 기록은 초 단위로 올린다`() {
        val expected = ExpectedRecord.of(3_000.0, 18L * 60_000, 5_000.0)

        assertEquals(0L, expected % 1_000)
    }

    @Test
    fun `측정 거리와 목표 거리가 같으면 측정 기록을 초 단위로 올려 그대로 쓴다`() {
        assertEquals(30L * 60_000, ExpectedRecord.of(5_000.0, 30L * 60_000, 5_000.0))
        assertEquals(30L * 60_000 + 1_000, ExpectedRecord.of(5_000.0, 30L * 60_000 + 1, 5_000.0))
    }

    @Test
    fun `같은 입력은 같은 예상 기록을 낸다`() {
        val first = ExpectedRecord.of(4_000.0, 26L * 60_000, 10_000.0)

        repeat(3) { assertEquals(first, ExpectedRecord.of(4_000.0, 26L * 60_000, 10_000.0)) }
    }
}
