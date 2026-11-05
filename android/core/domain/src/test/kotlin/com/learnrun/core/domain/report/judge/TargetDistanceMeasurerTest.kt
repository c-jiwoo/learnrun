package com.learnrun.core.domain.report.judge

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.Pause
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.TrackSegment
import com.learnrun.core.domain.model.run.TrackSegmentKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.math.abs

// T020: 목표 거리 실측 기록(research 7절, data-model 1·8절, FR-035).
class TargetDistanceMeasurerTest {
    private val measurer = TargetDistanceMeasurer()
    private val startedAt = Instant.parse("2026-10-21T22:00:00Z")

    /** 경선을 따라 북쪽으로 간다. 위도 1도 = 111,194.93m라 거리가 위도 차에 정확히 비례한다. */
    private class Track(
        val startedAt: Instant,
    ) {
        val points = mutableListOf<RoutePoint>()
        private var meters = 0.0
        private var lastSecond = 0

        fun point(
            second: Int,
            accuracy: Double = 5.0,
        ) {
            points += RoutePoint(points.size, startedAt.plusSeconds(second.toLong()), LAT + meters / METERS_PER_DEGREE, LON, 30.0, accuracy)
            lastSecond = second
        }

        /** [toSecond]까지 10초마다 점을 찍으며 초속 [mps]로 간다. [record]가 false면 움직이기만 하고 점을 남기지 않는다. */
        fun run(
            toSecond: Int,
            mps: Double = 3.0,
            record: Boolean = true,
        ) {
            var second = lastSecond
            while (second < toSecond) {
                second += 10
                meters += mps * 10
                if (record) point(second) else lastSecond = second
            }
        }

        companion object {
            const val LAT = 37.5
            const val LON = 127.0
            const val METERS_PER_DEGREE = 6_371_000.0 * Math.PI / 180
        }
    }

    private fun track(build: Track.() -> Unit) = Track(startedAt).apply { point(0) }.apply(build).points

    private fun at(seconds: Double): Instant = startedAt.plusMillis((seconds * 1_000).toLong())

    private fun assertMs(
        expectedMs: Double,
        actual: Long,
    ) {
        if (abs(expectedMs - actual) > 2) throw AssertionError("expected ${expectedMs}ms but was ${actual}ms")
    }

    private fun assertInstant(
        expected: Instant,
        actual: Instant,
    ) = assertMs(0.0, Duration.between(expected, actual).toMillis())

    @Test
    fun `목표 거리를 넘는 두 점 사이를 시간으로 선형 보간한다`() {
        val points = track { run(600) }

        val record = measurer.measure(startedAt, points, emptyList(), emptyList(), 1_000.0)!!

        // 10초마다 30m, 1,000m는 330초(990m)와 340초(1,020m) 사이 333.33초에 있다.
        assertEquals(1_000.0, record.targetDistanceMeters)
        assertInstant(at(333.333), record.reachedAt)
        assertMs(333_333.0, record.movingMs)
    }

    @Test
    fun `일시정지와 멈춤 시간은 이동 시간에서 뺀다`() {
        val points =
            track {
                run(100)
                // 60초 일시정지, 제자리
                repeat(6) { point(110 + it * 10) }
                run(220)
                // 30초 멈춤, 제자리
                repeat(3) { point(230 + it * 10) }
                run(800)
            }
        val pauses = listOf(Pause(at(105.0), at(165.0), PauseKind.MANUAL))
        val segments = listOf(segment(TrackSegmentKind.STOPPED_EXCLUDED, 225.0, 255.0))

        val record = measurer.measure(startedAt, points, pauses, segments, 1_000.0)!!

        // 제자리 9점이 더해져 333.33초 + 90초에 닿는다. 일시정지 60초·멈춤 30초를 빼면 333.33초다.
        assertInstant(at(423.333), record.reachedAt)
        assertMs(333_333.0, record.movingMs)
    }

    @Test
    fun `겹친 일시정지와 멈춤은 한 번만 뺀다`() {
        val points =
            track {
                run(100)
                repeat(7) { point(110 + it * 10) }
                run(800)
            }
        val pauses = listOf(Pause(at(105.0), at(165.0), PauseKind.MANUAL))
        val segments = listOf(segment(TrackSegmentKind.STOPPED_EXCLUDED, 150.0, 175.0))

        val record = measurer.measure(startedAt, points, pauses, segments, 1_000.0)!!

        // 제외 구간 합집합은 105~175초 70초다.
        assertInstant(at(403.333), record.reachedAt)
        assertMs(333_333.0, record.movingMs)
    }

    @Test
    fun `일시정지 중 움직인 거리는 더하지 않는다`() {
        val points =
            track {
                run(150)
                run(800)
            }
        // 110~150초 점 5개(150m)는 일시정지 안이다.
        val pauses = listOf(Pause(at(105.0), at(155.0), PauseKind.MANUAL))

        val record = measurer.measure(startedAt, points, pauses, emptyList(), 1_000.0)!!

        // 100초 300m, 160초 330m, 이후 초속 3m로 1,000m는 383.33초다. 이동 시간은 일시정지 50초를 뺀 333.33초다.
        assertInstant(at(383.333), record.reachedAt)
        assertMs(333_333.0, record.movingMs)
    }

    @Test
    fun `신호 불량과 앱 공백 사이 거리는 메우지 않는다`() {
        val points =
            track {
                run(200)
                run(260, record = false)
                run(900)
            }
        val segments = listOf(segment(TrackSegmentKind.SIGNAL_LOST, 200.0, 270.0))

        val record = measurer.measure(startedAt, points, emptyList(), segments, 1_000.0)!!

        // 200초 600m, 270초 600m(공백 뒤 첫 점은 새 기준점), 280초부터 다시 쌓여 1,000m는 403.33초다.
        // 신호 불량 시간은 이동 시간에 들어간다.
        assertInstant(at(403.333), record.reachedAt)
        assertMs(403_333.0, record.movingMs)

        val appGap = listOf(segment(TrackSegmentKind.APP_GAP, 200.0, 260.0))
        val resumed = measurer.measure(startedAt, points, emptyList(), appGap, 1_000.0)!!
        // 앱 공백 60초는 이동 시간에서도 뺀다.
        assertInstant(at(403.333), resumed.reachedAt)
        assertMs(343_333.0, resumed.movingMs)
    }

    @Test
    fun `정확도가 나쁜 점은 거리에 쓰지 않는다`() {
        val points =
            track { run(800) }.map { if (it.seq == 20) it.copy(latitude = it.latitude + 0.0005, accuracyMeters = 50.0) else it }

        val record = measurer.measure(startedAt, points, emptyList(), emptyList(), 1_000.0)!!

        assertInstant(at(333.333), record.reachedAt)
    }

    @Test
    fun `목표 거리를 못 채우면 null이다`() {
        val points = track { run(300) }

        assertNull(measurer.measure(startedAt, points, emptyList(), emptyList(), 1_000.0))
        assertNull(measurer.measure(startedAt, emptyList(), emptyList(), emptyList(), 1_000.0))
        assertNull(measurer.measure(startedAt, track { }, emptyList(), emptyList(), 1_000.0))
    }

    @Test
    fun `측정 기록도 같은 방식으로 계산하고 001 실측 기록으로 옮긴다`() {
        // 측정(003)은 3km를 일시정지 없이 뛴다. 달리기 종류와 관계없이 경로 점만으로 계산한다.
        val points = track { run(1_200, mps = 3.5) }
        val runId = Id(UUID(0, 9))
        val calculatedAt = at(2_000.0)

        val record = measurer.measure(startedAt, points, emptyList(), emptyList(), 3_000.0)!!
        val measurement = record.toMeasurement(runId, calculatedAt, "report-1")

        assertMs(857_142.857, record.movingMs)
        assertEquals(runId, measurement.runId)
        assertEquals(3_000.0, measurement.targetDistanceMeters)
        assertEquals(record.movingMs, measurement.movingMs)
        assertEquals(record.reachedAt, measurement.reachedAt)
        assertEquals(calculatedAt, measurement.calculatedAt)
        assertEquals("report-1", measurement.ruleVersion)
    }

    private fun segment(
        kind: TrackSegmentKind,
        from: Double,
        to: Double,
    ) = TrackSegment(0, kind, at(from), at(to), null, null, false)
}
