package com.learnrun.core.domain.tracking

import com.learnrun.core.domain.model.run.WeatherHour
import com.learnrun.core.domain.tracking.HeadwindDetector.Event
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.ReplayTrack
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

// T076: 맞바람 구간과 안내(FR-033~036, research 15절).
class HeadwindDetectorTest {
    private val westWind = listOf(WeatherHour(TrackReplaySource.DEFAULT_START, windSpeedMps = 6.0, windDirectionDegrees = 270.0))

    /** 재생 스트림 점을 거리와 함께 넣는다. */
    private fun replay(
        track: ReplayTrack,
        weather: List<WeatherHour> = track.weather,
    ): List<Event> = replayTimed(track, weather).map { it.second }

    /** 이벤트마다 그 이벤트를 낸 점의 시각(실제 안내 시각)을 같이 남긴다. [resetAtSecond]초 점 앞에서 reset()한다. */
    private fun replayTimed(
        track: ReplayTrack,
        weather: List<WeatherHour> = track.weather,
        detector: HeadwindDetector = HeadwindDetector(weather),
        resetAtSecond: Long? = null,
    ): List<Pair<Instant, Event>> {
        var distance = 0.0
        var previous: LocationFix? = null
        val events = mutableListOf<Pair<Instant, Event>>()
        track.fixes.forEach { fix ->
            previous?.let { distance += Geo.distanceMeters(it, fix) }
            previous = fix
            val at = TrackReplaySource.DEFAULT_START.plusNanos(fix.elapsedRealtimeNanos)
            if (fix.elapsedRealtimeNanos / SECOND_NANOS == resetAtSecond) detector.reset()
            events += detector.add(HeadwindDetector.Point(at, fix.latitude, fix.longitude, distance)).map { at to it }
        }
        val end = track.fixes.last().let { TrackReplaySource.DEFAULT_START.plusNanos(it.elapsedRealtimeNanos) }
        return events + detector.finish().map { end to it }
    }

    /** 북쪽으로 같은 경도를 따라 [meters]만큼 간 점. 방위가 정확히 0도다. */
    private fun north(
        second: Long,
        meters: Double,
    ) = HeadwindDetector.Point(
        TrackReplaySource.DEFAULT_START.plusSeconds(second),
        BASE_LAT + meters / METERS_PER_DEG_LAT,
        BASE_LON,
        meters,
    )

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
    fun `3분 반복 금지는 묶음 시작이 아니라 실제로 안내한 시각부터 잰다`() {
        val track = TrackReplaySource.legs(ReplayStream.WEST_WIND_6MPS, listOf(TrackReplaySource.Leg(240, 2.5, 270.0)))

        val events = replayTimed(track, westWind)

        val (enteredAt, entered) = events.single { it.second is Event.Entered }
        val (announcedAt, announce) = events.single { it.second is Event.Announce }
        assertTrue((entered as Event.Entered).announce)
        // 구간 시작은 첫 묶음 시작점, 안내는 첫 묶음이 끝난 점에서 나간다.
        assertTrue(entered.startedAt.isBefore(enteredAt))
        assertEquals(announcedAt, (announce as Event.Announce).at)
        assertTrue(Duration.between(enteredAt, announcedAt) >= Duration.ofMinutes(3), "안내 간격 ${Duration.between(enteredAt, announcedAt)}")
    }

    @Test
    fun `맞바람을 벗어났다 3분 안에 다시 들어오면 구간은 새로 열지만 안내하지 않는다`() {
        // 서쪽 100m(맞바람) → 동쪽 200m → 서쪽 200m. 다시 들어오는 때는 첫 안내 뒤 약 2분이다.
        val track =
            TrackReplaySource.legs(
                ReplayStream.WEST_WIND_6MPS,
                listOf(TrackReplaySource.Leg(40, 2.5, 270.0), TrackReplaySource.Leg(80, 2.5, 90.0), TrackReplaySource.Leg(80, 2.5, 270.0)),
            )

        val events = replay(track, westWind)

        assertEquals(listOf(true, false), events.filterIsInstance<Event.Entered>().map { it.announce })
        assertTrue(events.filterIsInstance<Event.Left>().isNotEmpty())
        assertEquals(0, events.count { it is Event.Announce })
    }

    @Test
    fun `reset 뒤에는 맞바람 상태가 끝나 다음 맞바람을 새 구간으로 열고 3분 제한은 이어진다`() {
        // 서쪽으로만 160초. 80초에 신호가 끊겼다 이어진 것처럼 reset한다.
        val track = TrackReplaySource.legs(ReplayStream.WEST_WIND_6MPS, listOf(TrackReplaySource.Leg(160, 2.5, 270.0)))

        val events = replayTimed(track, westWind, resetAtSecond = 80).map { it.second }

        val entered = events.filterIsInstance<Event.Entered>()
        assertEquals(listOf(true, false), entered.map { it.announce })
        assertTrue(entered[1].startedAt >= TrackReplaySource.DEFAULT_START.plusSeconds(80), "reset 뒤 구간은 끊긴 뒤 점에서 시작한다")
        assertEquals(0, events.count { it is Event.Announce })
    }

    @Test
    fun `맞바람 성분이 정확히 5ms면 맞바람이고 그보다 작으면 아니다`() {
        fun judge(windMps: Double): List<Event> {
            val detector = HeadwindDetector(listOf(WeatherHour(TrackReplaySource.DEFAULT_START, windMps, windDirectionDegrees = 0.0)))
            return detector.add(north(0, 0.0)) + detector.add(north(40, 100.0))
        }

        val atLimit = judge(5.0).single() as Event.Entered
        assertEquals(5.0, atLimit.headwindMps, 1e-9)
        assertEquals(0.0, atLimit.headingDegrees, 1e-9)
        assertEquals(emptyList<Event>(), judge(4.99))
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

    private companion object {
        const val SECOND_NANOS = 1_000_000_000L
        const val BASE_LAT = 37.5
        const val BASE_LON = 127.0
        const val METERS_PER_DEG_LAT = 111_320.0
    }
}
