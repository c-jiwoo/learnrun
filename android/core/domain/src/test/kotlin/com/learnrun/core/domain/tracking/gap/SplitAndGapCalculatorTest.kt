package com.learnrun.core.domain.tracking.gap

import com.learnrun.core.domain.tracking.AltitudeSource
import com.learnrun.core.domain.tracking.Geo
import com.learnrun.core.domain.tracking.SplitCalculator
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T025: 1km 구간 보간과 GAP 단일 계산식(research 9절, FR-006).
class SplitAndGapCalculatorTest {
    @Test
    fun `1km 경계는 두 점 사이를 선형 보간한다`() {
        val splits = SplitCalculator()
        // 3초마다 7.5m씩, 경계 1,000m는 398초와 401초 사이 400초에 있다.
        val done = (0..500 step 3).flatMap { second -> splits.add(second * 2.5, second * 1_000L) }

        assertEquals(1, done.size)
        assertEquals(0, done[0].index)
        assertEquals(400_000L, done[0].movingMs)
        assertEquals(400.0, done[0].paceSecPerKm!!, 1e-6)
    }

    @Test
    fun `마지막 잔여 구간을 낸다`() {
        val splits = SplitCalculator()
        splits.add(1_000.0, 400_000)
        splits.add(1_250.0, 500_000)

        val rest = splits.finish(1_250.0, 500_000)!!

        assertEquals(1, rest.index)
        assertEquals(250.0, rest.distanceMeters, 1e-9)
        assertEquals(100_000L, rest.movingMs)
        assertEquals(400.0, rest.paceSecPerKm!!, 1e-6)
    }

    @Test
    fun `평지는 Minetti 식 값 그대로이고 경사는 ±0_25로 자른다`() {
        assertEquals(3.6, GapCalculator.cost(0.0), 1e-12)
        assertEquals(1.0, GapCalculator.factor(0.0), 1e-12)
        assertEquals(GapCalculator.factor(0.25), GapCalculator.factor(0.4), 1e-12)
        assertEquals(GapCalculator.factor(-0.25), GapCalculator.factor(-0.4), 1e-12)
        // 5% 오르막 C(0.05)=4.6086… → 평지 등가 페이스가 더 빠르다.
        assertEquals(
            155.4 * 0.05 * 0.05 * 0.05 * 0.05 * 0.05 - 30.4 * 0.05 * 0.05 * 0.05 * 0.05 - 43.3 * 0.05 * 0.05 * 0.05 + 46.3 * 0.05 * 0.05 +
                19.5 * 0.05 +
                3.6,
            GapCalculator.cost(0.05),
            1e-9,
        )
        assertTrue(GapCalculator.gapPace(400.0, 0.05) < 400.0)
    }

    @Test
    fun `수평 30m 미만이면 경사를 계산하지 않는다`() {
        val window = LiveGapWindow()
        (0..11).forEach { window.add(GapPoint(it * 2.5, 10.0 + it * 0.125, it * 1_000L)) }

        assertNull(window.grade())
        assertNull(window.current(400.0, AltitudeSource.GNSS))
        window.add(GapPoint(12 * 2.5, 10.0 + 12 * 0.125, 12_000))
        assertEquals(0.05, window.grade()!!, 1e-9)
    }

    @Test
    fun `5% 언덕 1km에서 LiveGap은 30m 이후 매초 나오고 구간 GAP와 같은 식이다`() {
        val track = TrackReplaySource.load(ReplayStream.HILL_5PCT_1KM)
        val altitudes = track.pressure.associateBy { it.elapsedRealtimeNanos }
        val window = LiveGapWindow()
        val points = mutableListOf<GapPoint>()
        val live = mutableListOf<Double?>()
        var distance = 0.0
        var previous = track.fixes.first()
        track.fixes.forEach { fix ->
            distance += Geo.distanceMeters(previous, fix)
            previous = fix
            val point =
                GapPoint(distance, altitudes.getValue(fix.elapsedRealtimeNanos).altitudeMeters, fix.elapsedRealtimeNanos / 1_000_000)
            points += point
            window.add(point)
            live += window.current(400.0, AltitudeSource.BAROMETER)?.gapPaceSecPerKm
        }

        val firstLive = live.indexOfFirst { it != null }
        assertTrue(firstLive in 12..13, "첫 LiveGap ${firstLive}초")
        assertTrue(live.drop(firstLive).all { it != null })
        val expected = GapCalculator.gapPace(400.0, 0.05)
        assertEquals(expected, live.last()!!, 1.0)
        val split = GapCalculator.splits(points).first()
        // 구간 이동 시간 / 등가 거리. 2.5m/s(400초/km)를 5% 보정한 값과 같다.
        assertEquals(expected, split.paceSecPerKm!!, 1.0)
    }

    @Test
    fun `고도 점이 없으면 구간 GAP는 빈 목록이다`() {
        assertEquals(emptyList<Any>(), GapCalculator.splits(emptyList()))
        assertNull(LiveGapWindow().current(400.0, AltitudeSource.GNSS))
    }

    @Test
    fun `GNSS 고도는 5점 중앙값으로 평활한다`() {
        val smoother = AltitudeSmoother()
        val smoothed = listOf(10.0, 11.0, 40.0, 12.0, 13.0).map { smoother.add(it) }

        assertEquals(12.0, smoothed.last())
    }
}
