package com.learnrun.core.domain.report.elevation

import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.fixtures.report.ReportGoldenSamples
import com.learnrun.core.fixtures.report.ReportTracks
import com.learnrun.core.fixtures.report.ReportTracks.Leg
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T040: DEM 조회 표본 추출(10m 간격, 최대 4,000점).
class ElevationSamplerTest {
    private val start = ReportGoldenSamples.RUN_START

    @Test
    fun `누적 거리 10m 간격으로 경로 위 좌표를 보간한다`() {
        // 360초/km로 60초 = 166.67m → 0, 10, …, 160m 17점.
        val route = ReportTracks.route(start, listOf(Leg(60, 360.0)))

        val samples = ElevationSampler.sample(route, emptyList(), emptyList())

        assertEquals(17, samples.size)
        samples.forEachIndexed { index, sample ->
            assertEquals(index * 10.0, sample.distanceMeters, 1e-9)
            assertEquals(ReportTracks.START_LATITUDE + sample.distanceMeters / ReportTracks.METERS_PER_DEGREE, sample.latitude, 1e-9)
            assertEquals(ReportTracks.START_LONGITUDE, sample.longitude, 1e-12)
        }
    }

    @Test
    fun `일시정지 동안 제자리와 끊긴 구간은 거리가 늘지 않는다`() {
        // 100초 360(277.8m) → 일시정지 30초 → 신호 불량 20초(이동 55.6m는 버림) → 100초 360.
        val route = ReportTracks.route(start, listOf(Leg(100, 360.0), Leg(30, null), Leg(20, 360.0, emitPoints = false), Leg(100, 360.0)))
        val pauses = listOf(ReportTracks.pause(start, 100, 130, PauseKind.MANUAL))
        val segments = listOf(ReportTracks.segment(0, start, TrackSegmentKind.SIGNAL_LOST, 130, 150))

        val samples = ElevationSampler.sample(route, pauses, segments)

        // 277.78 + 277.78 = 555.56m → 0~550m 56점.
        assertEquals(56, samples.size)
        assertEquals(550.0, samples.last().distanceMeters, 1e-9)
        // 280m 표본은 끊긴 뒤 첫 점(실제로는 333.3m 지점)부터 2.2m 간 곳이다.
        val after = samples.first { it.distanceMeters == 280.0 }
        val expectedMeters = 20 * 1_000.0 / 360 + 280.0
        assertEquals(ReportTracks.START_LATITUDE + expectedMeters / ReportTracks.METERS_PER_DEGREE, after.latitude, 1e-9)
    }

    @Test
    fun `4,000점을 넘으면 간격을 넓혀 경로 전체를 덮는다`() {
        // 300초/km로 4시간 = 48km.
        val route = ReportTracks.route(start, listOf(Leg(14_400, 300.0)))

        val samples = ElevationSampler.sample(route, emptyList(), emptyList())

        assertEquals(4_000, samples.size)
        assertEquals(0.0, samples.first().distanceMeters)
        assertEquals(48_000.0, samples.last().distanceMeters, 1e-3)
        assertTrue(samples.zipWithNext().all { (a, b) -> b.distanceMeters > a.distanceMeters })
    }

    @Test
    fun `점이 없으면 표본도 없고 한 점이면 그 점 하나다`() {
        assertEquals(emptyList<ElevationSample>(), ElevationSampler.sample(emptyList(), emptyList(), emptyList()))
        val one = ReportTracks.route(start, emptyList())
        assertEquals(
            listOf(ElevationSample(0.0, ReportTracks.START_LATITUDE, ReportTracks.START_LONGITUDE)),
            ElevationSampler.sample(one, emptyList(), emptyList()),
        )
    }

    @Test
    fun `넘치는 표본은 처음과 끝을 남기고 고르게 솎는다`() {
        val samples = List(9) { ElevationSample(it * 10.0, 37.5, 127.0) }

        val limited = ElevationSampler.limit(samples, maxPoints = 5)

        assertEquals(listOf(0.0, 20.0, 40.0, 60.0, 80.0), limited.map { it.distanceMeters })
        assertEquals(samples, ElevationSampler.limit(samples, maxPoints = 9))
    }
}
