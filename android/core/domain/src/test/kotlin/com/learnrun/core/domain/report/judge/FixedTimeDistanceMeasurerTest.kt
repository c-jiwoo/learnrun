package com.learnrun.core.domain.report.judge

import com.learnrun.core.domain.model.run.Pause
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.TrackSegment
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.fixtures.report.ReportGoldenSamples.RUN_START
import com.learnrun.core.fixtures.report.ReportTracks
import com.learnrun.core.fixtures.report.ReportTracks.Leg
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class FixedTimeDistanceMeasurerTest {
    private val measurer = FixedTimeDistanceMeasurer()

    @Test
    fun `32분에 끝내도 이동 30분에 처음 닿은 거리만 보간한다`() {
        val route = ReportTracks.route(RUN_START, listOf(Leg(1920, 1_800_000.0 / 4700)), baseAltitude = null)
        val result = measurer.measure(RUN_START, route, emptyList(), emptyList(), 1_800_000)!!

        assertEquals(4700.0, result.distanceMeters, 0.01)
        assertEquals(RUN_START.plusSeconds(1800), result.reachedAt)
        assertEquals(1_800_000, result.fixedDurationMs)
    }

    @Test
    fun `15분 달리고 3분 쉬고 15분 달리면 이동 30분은 33분 시점이다`() {
        val route = ReportTracks.route(RUN_START, listOf(Leg(1980, 400.0)), baseAltitude = null)
        val pause = Pause(RUN_START.plusSeconds(900), RUN_START.plusSeconds(1080), PauseKind.MANUAL)
        val result = measurer.measure(RUN_START, route, listOf(pause), emptyList(), 1_800_000)!!

        assertEquals(RUN_START.plusSeconds(1980), result.reachedAt)
        // 제외 경계가 경로 점 사이에 있어도 이동 시간과 같은 비율로 거리에서 뺀다.
        assertEquals(4500.0, result.distanceMeters, 0.1)
    }

    @Test
    fun `겹친 정지와 일시정지는 한 번만 제외한다`() {
        val route = ReportTracks.route(RUN_START, listOf(Leg(1980, 400.0)), baseAltitude = null)
        val pause = Pause(RUN_START.plusSeconds(900), RUN_START.plusSeconds(1020), PauseKind.MANUAL)
        val stop =
            TrackSegment(0, TrackSegmentKind.STOPPED_EXCLUDED, RUN_START.plusSeconds(960), RUN_START.plusSeconds(1080), null, null, false)

        assertEquals(
            RUN_START.plusSeconds(1980),
            measurer.measure(RUN_START, route, listOf(pause), listOf(stop), 1_800_000)!!.reachedAt,
        )
    }

    @Test
    fun `고정 시간에 못 닿거나 경로가 없으면 추정하지 않는다`() {
        val route = ReportTracks.route(RUN_START, listOf(Leg(1799, 400.0)), baseAltitude = null)
        assertNull(measurer.measure(RUN_START, route, emptyList(), emptyList(), 1_800_000))
        assertNull(measurer.measure(RUN_START, emptyList(), emptyList(), emptyList(), 1_800_000))
    }

    // S15P31E104-547: 006이 고정 시간을 채운 tick에 바로 끝내면 마지막 GPS 점이 고정 시간 직전에 남는다(실기기 599.71초 점, 600.31초 종료).

    @Test
    fun `마지막 점이 고정 시간 직전이면 종료 시각까지 이동 시간을 세고 거리는 마지막 점 값이다`() {
        val route = ReportTracks.route(RUN_START, listOf(Leg(599, 375.0)), baseAltitude = null)
        val endedAt = RUN_START.plusMillis(600_314)

        assertNull(measurer.measure(RUN_START, route, emptyList(), emptyList(), 600_000))
        val result = measurer.measure(RUN_START, route, emptyList(), emptyList(), 600_000, endedAt)!!

        assertEquals(RUN_START.plusSeconds(600), result.reachedAt)
        // 점이 없는 꼬리 구간은 페이스로 채우지 않는다. 599초까지 1,000m/375초로 달린 거리다.
        assertEquals(599 * 1000.0 / 375, result.distanceMeters, 0.01)
    }

    @Test
    fun `종료 시각까지 세도 고정 시간에 못 닿거나 꼬리 구간이 제외 구간이면 비운다`() {
        val route = ReportTracks.route(RUN_START, listOf(Leg(599, 375.0)), baseAltitude = null)
        val endedAt = RUN_START.plusMillis(600_314)

        assertNull(measurer.measure(RUN_START, route, emptyList(), emptyList(), 601_000, endedAt))
        val pause = Pause(RUN_START.plusMillis(599_500), endedAt, PauseKind.MANUAL)
        assertNull(measurer.measure(RUN_START, route, listOf(pause), emptyList(), 600_000, endedAt))
        val stop = TrackSegment(0, TrackSegmentKind.STOPPED_EXCLUDED, RUN_START.plusMillis(599_500), endedAt, null, null, false)
        assertNull(measurer.measure(RUN_START, route, emptyList(), listOf(stop), 600_000, endedAt))
        // 종료 시각이 마지막 점보다 앞이면 꼬리 구간이 없다.
        assertNull(measurer.measure(RUN_START, route, emptyList(), emptyList(), 600_000, RUN_START.plusSeconds(598)))
    }

    @Test
    fun `종료 시각 전에 이미 고정 시간에 닿았으면 결과가 같다`() {
        val route = ReportTracks.route(RUN_START, listOf(Leg(1920, 1_800_000.0 / 4700)), baseAltitude = null)

        assertEquals(
            measurer.measure(RUN_START, route, emptyList(), emptyList(), 1_800_000),
            measurer.measure(RUN_START, route, emptyList(), emptyList(), 1_800_000, RUN_START.plusSeconds(1921)),
        )
    }

    // 신호 끊김·앱 공백·거부된 점은 목표 거리 실측(TargetDistanceMeasurer)과 같은 규칙이다.
    // 신호 불량 시간은 이동 시간에 넣고 앱 공백은 뺀다. 두 경우 모두 공백 사이 거리는 메우지 않고 공백 뒤 첫 점을 새 기준점으로 쓴다.
    // 거부된 점은 건너뛰고 앞뒤 채택 점 사이 거리를 시간 비율로 나눈다.

    @Test
    fun `신호 불량 시간은 이동 시간에 넣고 공백 사이 거리는 메우지 않는다`() {
        val points =
            track {
                run(200)
                run(260, record = false)
                run(900)
            }
        val segments = listOf(segment(TrackSegmentKind.SIGNAL_LOST, 200, 270))

        val result = measurer.measure(RUN_START, points, emptyList(), segments, 400_000)!!

        // 200초 600m, 270초 600m(새 기준점), 이후 초속 3m라 이동 400초(벽시계 400초)에 990m다.
        assertEquals(at(400), result.reachedAt)
        assertEquals(990.0, result.distanceMeters, 0.01)
        assertSameAsTargetDistance(points, segments, result, expectedMovingMs = 400_000)
    }

    @Test
    fun `앱 공백은 이동 시간에서 빼고 공백 사이 거리는 메우지 않는다`() {
        val points =
            track {
                run(200)
                run(260, record = false)
                run(900)
            }
        val segments = listOf(segment(TrackSegmentKind.APP_GAP, 200, 260))

        val result = measurer.measure(RUN_START, points, emptyList(), segments, 400_000)!!

        // 앱 공백 60초를 빼 이동 400초는 460초다. 260~270초는 이동 시간이지만 새 기준점까지라 거리는 0이다.
        assertEquals(at(460), result.reachedAt)
        assertEquals(600.0 + 3 * 190, result.distanceMeters, 0.01)
        assertSameAsTargetDistance(points, segments, result, expectedMovingMs = 400_000)
    }

    @Test
    fun `정확도가 나쁜 점은 건너뛰고 앞뒤 채택 점 사이를 보간한다`() {
        // 200·210초 점은 정확도 50m라 거부된다. 10초를 넘지 않아 신호 불량은 아니다. 190초 570m와 220초 660m 사이를 시간 비율로 나눈다.
        val points = withBadAccuracy(track { run(600) }, 20..21)

        val result = measurer.measure(RUN_START, points, emptyList(), emptyList(), 205_000)!!

        assertEquals(at(205), result.reachedAt)
        assertEquals(615.0, result.distanceMeters, 0.01)
        assertSameAsTargetDistance(points, emptyList(), result, expectedMovingMs = 205_000)
    }

    @Test
    fun `정확도가 나쁜 점이 10초를 넘으면 006 필터처럼 신호 불량으로 보고 거리를 메우지 않는다`() {
        // 200~240초 점 5개가 거부돼 필터가 신호 불량을 연다. 250초 점은 새 기준점이라 190~250초 거리는 0이다.
        val points = withBadAccuracy(track { run(600) }, 20..24)

        val result = measurer.measure(RUN_START, points, emptyList(), emptyList(), 300_000)!!

        assertEquals(at(300), result.reachedAt)
        assertEquals(570.0 + 3 * 50, result.distanceMeters, 0.01)
        assertSameAsTargetDistance(points, emptyList(), result, expectedMovingMs = 300_000)
    }

    @Test
    fun `신호 불량 뒤 거부된 점과 앱 공백이 섞여도 같은 규칙을 쓴다`() {
        val points =
            track {
                run(200)
                run(260, record = false)
                run(500)
                run(560, record = false)
                run(900)
            }.let { withBadAccuracy(it, 21..21) }
        val segments =
            listOf(
                segment(TrackSegmentKind.SIGNAL_LOST, 200, 270),
                segment(TrackSegmentKind.APP_GAP, 500, 560),
            )

        val result = measurer.measure(RUN_START, points, emptyList(), segments, 600_000)!!

        // 신호 불량 뒤 첫 점(270초)은 정확도가 나빠 280초가 새 기준점이다. 앱 공백 60초를 빼 이동 600초는 660초다.
        // 거리: 200초까지 600m, 280~500초 660m, 570~660초 270m.
        assertEquals(at(660), result.reachedAt)
        assertEquals(1530.0, result.distanceMeters, 0.01)
        assertSameAsTargetDistance(points, segments, result, expectedMovingMs = 600_000)
    }

    @Test
    fun `한 점 사이의 겹친 일시정지 여러 개는 합쳐서 한 번만 뺀다`() {
        val points = track { run(900) }
        // 100~110초 사이에 102~103, 104~106, 105~107초 일시정지. 합치면 102~103, 104~107초로 4초다.
        val pauses =
            listOf(
                Pause(at(104), at(106), PauseKind.MANUAL),
                Pause(at(102), at(103), PauseKind.MANUAL),
                Pause(at(105), at(107), PauseKind.MANUAL),
            )

        val result = measurer.measure(RUN_START, points, pauses, emptyList(), 400_000)!!

        // 110초에 이동 106초·318m(100~110초 30m 중 이동 6초분 18m), 이후 초속 3m라 이동 400초는 404초 1,200m다.
        assertEquals(at(404), result.reachedAt)
        assertEquals(1200.0, result.distanceMeters, 0.01)
    }

    @Test
    fun `끝나지 않은 일시정지 뒤로는 이동 시간을 세지 않는다`() {
        val points = track { run(900) }
        val open = Pause(at(300), null, PauseKind.MANUAL)

        assertNull(measurer.measure(RUN_START, points, listOf(open), emptyList(), 400_000))
        assertEquals(at(250), measurer.measure(RUN_START, points, listOf(open), emptyList(), 250_000)!!.reachedAt)
    }

    private fun assertSameAsTargetDistance(
        points: List<RoutePoint>,
        segments: List<TrackSegment>,
        result: FixedTimeDistanceRecord,
        expectedMovingMs: Long,
    ) {
        val target = TargetDistanceMeasurer().measure(RUN_START, points, emptyList(), segments, result.distanceMeters)!!
        assertEquals(0.0, Duration.between(result.reachedAt, target.reachedAt).toMillis().toDouble(), 2.0)
        assertEquals(expectedMovingMs.toDouble(), target.movingMs.toDouble(), 2.0)
    }

    private fun withBadAccuracy(
        points: List<RoutePoint>,
        seqs: IntRange,
    ) = points.map { if (it.seq in seqs) it.copy(latitude = it.latitude + 0.0005, accuracyMeters = 50.0) else it }

    private fun at(seconds: Int): Instant = RUN_START.plusSeconds(seconds.toLong())

    private fun segment(
        kind: TrackSegmentKind,
        from: Int,
        to: Int,
    ) = TrackSegment(0, kind, at(from), at(to), null, null, false)

    /** 경선을 따라 북쪽으로 초속 3m, 10초마다 점을 찍는다. [record]가 false면 움직이기만 한다. */
    private fun track(build: Track.() -> Unit) = Track().apply { point(0) }.apply(build).points

    private class Track {
        val points = mutableListOf<RoutePoint>()
        private var meters = 0.0
        private var lastSecond = 0

        fun point(second: Int) {
            points += RoutePoint(points.size, RUN_START.plusSeconds(second.toLong()), LAT + meters / METERS_PER_DEGREE, LON, 30.0, 5.0)
            lastSecond = second
        }

        fun run(
            toSecond: Int,
            record: Boolean = true,
        ) {
            var second = lastSecond
            while (second < toSecond) {
                second += 10
                meters += 30.0
                if (record) point(second) else lastSecond = second
            }
        }

        companion object {
            const val LAT = 37.5
            const val LON = 127.0
            const val METERS_PER_DEGREE = 6_371_000.0 * Math.PI / 180
        }
    }
}
