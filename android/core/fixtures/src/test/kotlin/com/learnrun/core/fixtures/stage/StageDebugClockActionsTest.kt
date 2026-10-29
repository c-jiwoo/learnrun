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
}
