package com.learnrun.core.fixtures.stage

import com.learnrun.core.domain.common.Clock
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId

class StageDebugClockActionsTest {
    @Test
    fun `월요일 이동과 시간대 변경 후 reset은 움직이는 실제 시계를 다시 따른다`() {
        var actual = Instant.parse("2026-11-01T01:00:00Z")
        val real =
            object : Clock {
                override fun now() = actual

                override fun zoneId() = ZoneId.of("UTC")
            }
        val clock = StageDebugClockActions(real)
        assertEquals(actual, clock.now())
        clock.baseline()
        assertEquals("2026-10-19T09:00+09:00[Asia/Seoul]", clock.now().atZone(clock.zoneId()).toString())
        clock.nextMonday()
        assertEquals(Instant.parse("2026-10-25T15:00:00Z"), clock.now())
        clock.changeZone(ZoneId.of("America/Los_Angeles"))
        assertEquals(Instant.parse("2026-10-25T15:00:00Z"), clock.now())
        clock.nextMonday()
        assertEquals(Instant.parse("2026-10-26T07:00:00Z"), clock.now())
        clock.nextMonday()
        // DST 종료 뒤에도 현지 월요일 0시다.
        assertEquals(Instant.parse("2026-11-02T08:00:00Z"), clock.now())
        actual = actual.plusSeconds(100)
        clock.reset()
        assertEquals(actual, clock.now())
        assertEquals(real.zoneId(), clock.zoneId())
        actual = actual.plusSeconds(10)
        assertEquals(actual, clock.now())
    }

    @Test
    fun `지정한 시각에 멈추고 시간대는 지금 값을 쓰며 reset하면 실제 시계로 돌아간다`() {
        val actual = Instant.parse("2026-11-03T02:00:00Z")
        val real =
            object : Clock {
                override fun now() = actual

                override fun zoneId() = ZoneId.of("Asia/Seoul")
            }
        val clock = StageDebugClockActions(real)
        assertEquals(false, clock.isFixed)
        clock.fix(Instant.parse("2026-11-03T22:00:00Z"))
        assertEquals(true, clock.isFixed)
        assertEquals("2026-11-04T07:00+09:00[Asia/Seoul]", clock.now().atZone(clock.zoneId()).toString())
        clock.reset()
        assertEquals(false, clock.isFixed)
        assertEquals(actual, clock.now())
    }
}
