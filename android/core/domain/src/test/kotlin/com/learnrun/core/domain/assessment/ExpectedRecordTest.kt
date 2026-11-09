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
    fun `3km를 18분에 달렸으면 5km 예상 기록은 30분 48초다`() {
        assertEquals((30L * 60 + 48) * 1_000, ExpectedRecord.of(3_000.0, 18L * 60_000, 5_000.0))
    }

    @Test
    fun `예상 기록은 초 단위로 올린다`() {
        // 같은 거리면 측정 기록을 그대로 쓰므로 올림만 보인다. 정확히 N초는 그대로, 1ms라도 넘으면 다음 초다.
        assertEquals(1_000L, ExpectedRecord.of(5_000.0, 1_000, 5_000.0))
        assertEquals(2_000L, ExpectedRecord.of(5_000.0, 1_001, 5_000.0))
        assertEquals(2_000L, ExpectedRecord.of(5_000.0, 1_999, 5_000.0))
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
