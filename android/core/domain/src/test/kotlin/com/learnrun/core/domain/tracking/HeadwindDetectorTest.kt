package com.learnrun.core.domain.tracking

import com.learnrun.core.domain.model.run.WeatherHour
import com.learnrun.core.domain.tracking.HeadwindDetector.Event
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.ReplayTrack
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T076: 맞바람 구간과 안내(FR-033~036, research 15절).
class HeadwindDetectorTest {
    private val westWind = listOf(WeatherHour(TrackReplaySource.DEFAULT_START, windSpeedMps = 6.0, windDirectionDegrees = 270.0))

    /** 재생 스트림 점을 거리와 함께 넣는다. */
    private fun replay(
        track: ReplayTrack,
        weather: List<WeatherHour> = track.weather,
    ): List<Event> {
        val detector = HeadwindDetector(weather)
        var distance = 0.0
        var previous: LocationFix? = null
        val events = mutableListOf<Event>()
        track.fixes.forEach { fix ->
            previous?.let { distance += Geo.distanceMeters(it, fix) }
            previous = fix
            val at = TrackReplaySource.DEFAULT_START.plusNanos(fix.elapsedRealtimeNanos)
            events += detector.add(HeadwindDetector.Point(at, fix.latitude, fix.longitude, distance))
        }
        return events + detector.finish()
    }

    @Test
    fun `서풍 6ms에 서쪽으로 100m 가면 맞바람이고 동쪽으로 돌면 구간이 닫힌다`() {
        val events = replay(TrackReplaySource.load(ReplayStream.WEST_WIND_6MPS))

        val entered = events.filterIsInstance<Event.Entered>().single()
        assertTrue(entered.announce)
        assertEquals(6.0, entered.headwindMps, 0.1)
        assertEquals(270.0, entered.headingDegrees, 1.0)
        assertEquals(1, events.count { it is Event.Left })
        assertEquals(0, events.count { it is Event.Announce })
    }

    @Test
    fun `맞바람이 4분 이어지면 3분 안에는 다시 말하지 않고 3분 뒤 한 번 말한다`() {
        val track = TrackReplaySource.legs(ReplayStream.WEST_WIND_6MPS, listOf(TrackReplaySource.Leg(240, 2.5, 270.0)))

        val events = replay(track, westWind)

        assertEquals(1, events.count { it is Event.Entered && it.announce })
        assertEquals(1, events.count { it is Event.Announce })
    }

    @Test
    fun `날씨가 비어 있으면 계산하지 않는다`() {
        val events = replay(TrackReplaySource.load(ReplayStream.WEST_WIND_6MPS), weather = emptyList())

        assertEquals(emptyList<Event>(), events)
    }

    @Test
    fun `마지막 50m 이상 잔여 구간도 판정한다`() {
        // 서쪽으로 160m(64초). 100m 묶음 하나 뒤 60m가 남는다. 첫 묶음은 동쪽이라 맞바람이 아니다.
        val track =
            TrackReplaySource.legs(
                ReplayStream.WEST_WIND_6MPS,
                listOf(TrackReplaySource.Leg(41, 2.5, 90.0), TrackReplaySource.Leg(24, 2.5, 270.0)),
            )

        val events = replay(track, westWind)

        assertEquals(1, events.count { it is Event.Entered })
    }
}
