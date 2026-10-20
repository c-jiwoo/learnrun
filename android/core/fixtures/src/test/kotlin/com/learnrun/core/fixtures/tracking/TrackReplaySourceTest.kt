package com.learnrun.core.fixtures.tracking

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

// T009: 재생 스트림은 같은 이름이면 같은 값을 내고, 시계는 wall clock과 elapsedRealtime을 따로 움직인다.
class TrackReplaySourceTest {
    @Test
    fun `같은 스트림은 늘 같은 점을 낸다`() {
        ReplayStream.entries.filter { it != ReplayStream.LONG_RUN_6H }.forEach { stream ->
            assertEquals(TrackReplaySource.load(stream).fixes.toList(), TrackReplaySource.load(stream).fixes.toList(), stream.name)
        }
    }

    @Test
    fun `터널 60초 동안은 위치가 없고 기대 거리는 끊긴 구간을 메우지 않는다`() {
        val track = TrackReplaySource.load(ReplayStream.TUNNEL_60S)

        assertEquals(240, track.fixes.count())
        assertEquals(119 * 2.5 * 2, track.expectedDistanceMeters, 1e-9)
        val seconds = track.fixes.map { it.elapsedRealtimeNanos / 1_000_000_000 }.toList()
        assertTrue(seconds.none { it in 120..179 })
    }

    @Test
    fun `6시간 스트림은 21,600점을 읽을 때 만든다`() {
        val track = TrackReplaySource.load(ReplayStream.LONG_RUN_6H)

        assertEquals(21_600, track.fixes.count())
        assertEquals(6 * 60 * 60 * 1_000L, track.durationMs)
    }

    @Test
    fun `기기 시각을 바꿔도 elapsedRealtime은 그대로다`() {
        val clock = ReplayClock()
        clock.advanceMs(1_000)
        val before = clock.now()

        clock.shiftWallClock(Duration.ofHours(9))

        assertEquals(1_000_000_000L, clock.elapsedRealtimeNanos())
        assertEquals(before.plus(Duration.ofHours(9)), clock.now())
    }

    @Test
    fun `재부팅하면 elapsedRealtime이 0부터 다시 가고 boot count가 오른다`() {
        val clock = ReplayClock()
        clock.advanceMs(5_000)
        val before = clock.now()

        clock.reboot(Duration.ofSeconds(30))

        assertEquals(0L, clock.elapsedRealtimeNanos())
        assertEquals(2, clock.bootCount())
        assertEquals(before.plusSeconds(30), clock.now())
    }
}
