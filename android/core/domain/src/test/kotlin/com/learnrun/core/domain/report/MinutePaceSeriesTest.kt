package com.learnrun.core.domain.report

import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.fixtures.report.ReportTracks
import com.learnrun.core.fixtures.report.ReportTracks.Leg
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Instant

// T007: 이동 시간 1분 창(research 2절, contracts/gap-elevation.md). 008과 같이 쓰는 공개 함수다.
class MinutePaceSeriesTest {
    private val start = Instant.parse("2026-10-20T06:00:00Z")

    // 360초/km = 1초에 1000/360m.
    private val metersPerSecond = 1_000.0 / 360.0

    @Test
    fun `일정한 페이스는 이동 1분마다 창 하나이고 창 페이스는 그 페이스다`() {
        val route = ReportTracks.route(start, listOf(Leg(300, 360.0)))

        val windows = MinutePaceSeries.build(route, emptyList(), emptyList(), null)

        assertEquals(5, windows.size)
        windows.forEachIndexed { index, window ->
            assertEquals(start.plusSeconds(index * 60L), window.startAt)
            assertEquals(start.plusSeconds(index * 60L + 60), window.endAt)
            assertEquals(60_000L, window.movingMs)
            assertEquals(60 * metersPerSecond, window.distanceMeters, 1e-6)
            assertNull(window.gapDistanceMeters)
            assertEquals(360.0, window.paceSecPerKm!!, 1e-6)
        }
    }

    @Test
    fun `마지막 창은 1분을 채우지 못해도 실제 길이로 넣는다`() {
        val route = ReportTracks.route(start, listOf(Leg(150, 360.0)))

        val windows = MinutePaceSeries.build(route, emptyList(), emptyList(), null)

        assertEquals(listOf(60_000L, 60_000L, 30_000L), windows.map { it.movingMs })
        assertEquals(30 * metersPerSecond, windows.last().distanceMeters, 1e-6)
        assertEquals(start.plusSeconds(150), windows.last().endAt)
    }

    @Test
    fun `자동·수동 일시정지와 STOPPED_EXCLUDED는 빼고 시계를 멈춘다`() {
        // 0~60 달림, 60~120 자동 일시정지, 120~180 달림, 180~240 수동 일시정지, 240~300 달림, 300~360 006 멈춤, 360~390 달림.
        val route =
            ReportTracks.route(
                start,
                listOf(
                    Leg(60, 360.0),
                    Leg(60, null),
                    Leg(60, 360.0),
                    Leg(60, null),
                    Leg(60, 360.0),
                    Leg(60, null),
                    Leg(30, 360.0),
                ),
            )
        val pauses =
            listOf(
                ReportTracks.pause(start, 60, 120, PauseKind.AUTO),
                ReportTracks.pause(start, 180, 240, PauseKind.MANUAL),
            )
        val segments = listOf(ReportTracks.segment(0, start, TrackSegmentKind.STOPPED_EXCLUDED, 300, 360))

        val windows = MinutePaceSeries.build(route, pauses, segments, null)

        assertEquals(listOf(60_000L, 60_000L, 60_000L, 30_000L), windows.map { it.movingMs })
        // 멈춘 동안은 창을 끊지 않고 시계만 멈추므로 다음 창은 다시 달리기 시작한 시각부터다.
        assertEquals(start.plusSeconds(120), windows[1].startAt)
        assertEquals(start.plusSeconds(180), windows[1].endAt)
        assertEquals(start.plusSeconds(240), windows[2].startAt)
        assertEquals(start.plusSeconds(360), windows[3].startAt)
        windows.forEach { assertEquals(360.0, it.paceSecPerKm!!, 1e-6) }
    }

    @Test
    fun `멈춘 구간이 1분 창 가운데 있으면 창은 이어지고 이동 시간만 센다`() {
        // 0~30 달림, 30~50 일시정지, 50~110 달림 → 첫 창은 0~80(이동 60초), 둘째 창은 80~110.
        val route = ReportTracks.route(start, listOf(Leg(30, 360.0), Leg(20, null), Leg(60, 360.0)))
        val pauses = listOf(ReportTracks.pause(start, 30, 50, PauseKind.AUTO))

        val windows = MinutePaceSeries.build(route, pauses, emptyList(), null)

        assertEquals(listOf(60_000L, 30_000L), windows.map { it.movingMs })
        assertEquals(start, windows[0].startAt)
        assertEquals(start.plusSeconds(80), windows[0].endAt)
        assertEquals(60 * metersPerSecond, windows[0].distanceMeters, 1e-6)
    }

    @Test
    fun `SIGNAL_LOST에서 창을 끊고 끊긴 구간은 어느 창에도 넣지 않는다`() {
        // 0~90 달림, 90~110 신호 끊김(점 없음), 110~180 달림.
        val route = ReportTracks.route(start, listOf(Leg(90, 360.0), Leg(20, 360.0, emitPoints = false), Leg(70, 360.0)))
        val segments = listOf(ReportTracks.segment(0, start, TrackSegmentKind.SIGNAL_LOST, 90, 110))

        val windows = MinutePaceSeries.build(route, emptyList(), segments, null)

        assertEquals(listOf(60_000L, 30_000L, 60_000L, 10_000L), windows.map { it.movingMs })
        assertEquals(start.plusSeconds(90), windows[1].endAt)
        assertEquals(start.plusSeconds(110), windows[2].startAt)
        // 끊긴 20초의 거리는 어느 창에도 없다.
        assertEquals(160 * metersPerSecond, windows.sumOf { it.distanceMeters }, 1e-6)
    }

    @Test
    fun `APP_GAP에서도 창을 끊는다`() {
        val route = ReportTracks.route(start, listOf(Leg(90, 360.0), Leg(30, 360.0, emitPoints = false), Leg(60, 360.0)))
        val segments = listOf(ReportTracks.segment(0, start, TrackSegmentKind.APP_GAP, 90, 120))

        val windows = MinutePaceSeries.build(route, emptyList(), segments, null)

        assertEquals(listOf(60_000L, 30_000L, 60_000L), windows.map { it.movingMs })
        assertEquals(start.plusSeconds(120), windows[2].startAt)
    }

    @Test
    fun `위치를 잃은 구간 사이에 점이 남아 있어도 그 구간은 빠진다`() {
        // 끊긴 동안 점이 계속 찍혔더라도(정확도 나쁜 점) 그 시간·거리는 창에 넣지 않는다.
        val route = ReportTracks.route(start, listOf(Leg(180, 360.0)))
        val segments = listOf(ReportTracks.segment(0, start, TrackSegmentKind.SIGNAL_LOST, 90, 110))

        val windows = MinutePaceSeries.build(route, emptyList(), segments, null)

        assertEquals(listOf(60_000L, 30_000L, 60_000L, 10_000L), windows.map { it.movingMs })
        assertEquals(160 * metersPerSecond, windows.sumOf { it.distanceMeters }, 1e-6)
    }

    @Test
    fun `HEADWIND는 계산에 영향이 없다`() {
        val route = ReportTracks.route(start, listOf(Leg(200, 360.0)))
        val headwind = listOf(ReportTracks.segment(0, start, TrackSegmentKind.HEADWIND, 30, 150))

        val plain = MinutePaceSeries.build(route, emptyList(), emptyList(), null)
        val withWind = MinutePaceSeries.build(route, emptyList(), headwind, null)

        assertEquals(plain, withWind)
    }

    @Test
    fun `점 사이 GAP 거리가 있으면 창 GAP 거리로 쓰고 null인 점 사이는 원 거리를 쓴다`() {
        val route = ReportTracks.route(start, listOf(Leg(120, 360.0)))
        // 첫 1분은 GAP 거리가 원 거리의 1.1배, 둘째 1분은 GAP 거리를 모른다.
        val gap = List(route.size - 1) { index -> if (index < 60) metersPerSecond * 1.1 else null }

        val windows = MinutePaceSeries.build(route, emptyList(), emptyList(), gap)

        assertEquals(2, windows.size)
        assertEquals(60 * metersPerSecond * 1.1, windows[0].gapDistanceMeters!!, 1e-6)
        assertEquals(360.0 / 1.1, windows[0].paceSecPerKm!!, 1e-6)
        assertEquals(60 * metersPerSecond, windows[1].gapDistanceMeters!!, 1e-6)
        assertEquals(360.0, windows[1].paceSecPerKm!!, 1e-6)
    }

    @Test
    fun `경로 점이 2개 미만이면 창이 없다`() {
        assertEquals(emptyList<MinutePace>(), MinutePaceSeries.build(emptyList(), emptyList(), emptyList(), null))
        val one = ReportTracks.route(start, emptyList())
        assertEquals(emptyList<MinutePace>(), MinutePaceSeries.build(one, emptyList(), emptyList(), null))
    }
}
