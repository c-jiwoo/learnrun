package com.learnrun.core.domain.tracking

import com.learnrun.core.domain.tracking.LocationFilter.SignalEvent
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.ReplayTrack
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T024: 위치 필터와 신호 불량 구간(research 4절, FR-007, SC-002).
class LocationFilterTest {
    private class Replay(
        val distance: Double,
        val events: List<SignalEvent>,
        val stored: Int,
    )

    /** 엔진처럼 1초마다 tick을 부르고 그 초의 점을 넣는다. */
    private fun replay(track: ReplayTrack): Replay {
        val filter = LocationFilter()
        val fixes = track.fixes.groupBy { it.elapsedRealtimeNanos / SECOND }
        var distance = 0.0
        var stored = 0
        val events = mutableListOf<SignalEvent>()
        for (second in 0..track.durationMs / 1_000) {
            filter.tick(second * SECOND)?.let { events += it }
            fixes[second].orEmpty().forEach { fix ->
                val outcome = filter.accept(fix)
                distance += outcome.distanceMeters
                if (outcome.store) stored += 1
                outcome.event?.let { events += it }
            }
        }
        return Replay(distance, events, stored)
    }

    @Test
    fun `400m 트랙 5바퀴는 2,000m ±3% 안이다`() {
        val result = replay(TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS))

        assertEquals(2_000.0, result.distance, 2_000.0 * 0.03)
        assertTrue(result.events.isEmpty())
    }

    @Test
    fun `터널 60초는 신호 불량 1개를 남기고 그 사이 거리는 0이다`() {
        val track = TrackReplaySource.load(ReplayStream.TUNNEL_60S)
        val result = replay(track)

        assertEquals(listOf(SignalEvent.Lost(119 * SECOND), SignalEvent.Recovered(180 * SECOND)), result.events)
        // 끊긴 사이(119초 → 180초, 약 152m)를 메우지 않는다.
        assertEquals(track.expectedDistanceMeters, result.distance, 1.0)
    }

    @Test
    fun `시간이 거꾸로 가거나 10ms를 넘는 점은 버린다`() {
        val filter = LocationFilter()
        val start = fix(0, 0.0)
        filter.accept(start)

        val reversed = filter.accept(fix(0, 5.0))
        val jump = filter.accept(fix(1, 15.0))
        val normal = filter.accept(fix(2, 5.0))

        assertFalse(reversed.store)
        assertFalse(jump.store)
        assertTrue(normal.counted)
        assertEquals(5.0, normal.distanceMeters, 0.01)
    }

    @Test
    fun `정확도 20m를 넘는 점은 저장하되 거리에서 뺀다`() {
        val filter = LocationFilter()
        filter.accept(fix(0, 0.0))

        val poor = filter.accept(fix(1, 3.0, accuracy = 25.0))
        val good = filter.accept(fix(2, 6.0))

        assertTrue(poor.store)
        assertFalse(poor.counted)
        assertEquals(0.0, poor.distanceMeters)
        assertEquals(6.0, good.distanceMeters, 0.01)
    }

    @Test
    fun `정확도 나쁜 점이 10초 넘게 이어지면 그 시작부터 신호 불량이다`() {
        val filter = LocationFilter()
        filter.accept(fix(0, 0.0))
        val events = (1..12).mapNotNull { filter.accept(fix(it, it * 2.5, accuracy = 30.0)).event }

        assertEquals(listOf(SignalEvent.Lost(1 * SECOND)), events)
        assertTrue(filter.signalLost)
    }

    @Test
    fun `멈춘 상태의 제자리 흔들림은 거리에 넣지 않는다`() {
        val filter = LocationFilter()
        filter.accept(fix(0, 0.0))

        val jitter = (1..10).map { filter.accept(fix(it, if (it % 2 == 0) 2.0 else -2.0), stopped = true).distanceMeters }

        assertEquals(0.0, jitter.sum())
    }

    private fun fix(
        second: Int,
        northMeters: Double,
        accuracy: Double = 4.0,
    ) = LocationFix(
        elapsedRealtimeNanos = second * SECOND,
        latitude = 37.5 + northMeters / 111_320.0,
        longitude = 127.0,
        altitudeMeters = null,
        accuracyMeters = accuracy,
        speedMps = null,
    )

    private companion object {
        const val SECOND = 1_000_000_000L
    }

    @Test
    fun `시작 뒤 점이 하나도 오지 않아도 시작 시각부터 10초가 넘으면 신호 불량이다`() {
        val filter = LocationFilter()
        filter.begin(5 * SECOND)

        assertEquals(null, filter.tick(15 * SECOND))
        assertEquals(SignalEvent.Lost(5 * SECOND), filter.tick(16 * SECOND))
        assertTrue(filter.signalLost)
    }
}
