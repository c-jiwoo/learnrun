package com.learnrun.core.domain.report.chart

import com.learnrun.core.domain.model.run.ElevationPoint
import com.learnrun.core.domain.model.run.ElevationProfile
import com.learnrun.core.domain.model.run.Pause
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.report.RouteTimeline
import com.learnrun.core.domain.tracking.LocationFilter
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.fixtures.report.ReportTracks
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.PI

class ChartRouteValidityTest {
    private val start = ChartRuns.START
    private val config = TrackingRuleConfig.DEFAULT

    private fun point(
        second: Long,
        meters: Double = second * 3.0,
        accuracy: Double = 5.0,
    ) = RoutePoint(second.toInt(), start.plusSeconds(second), 0.0, meters / 6_371_000 * 180 / PI, 50.0, accuracy)

    private fun data(points: List<RoutePoint>) = ReportTracks.tracking(points).copy(endedAt = points.lastOrNull()?.at ?: start)

    private fun profile() = ElevationProfile("test", (0..200).map { ElevationPoint(it * 10.0, 50.0) }, start)

    @Test
    fun `정확도 불량 점을 실시간과 결과 모두 제외해 94m 대신 6m로 계산한다`() {
        val points = listOf(point(0), point(1, 50.0, 40.0), point(2))
        val tracking = data(points)
        val filter = LocationFilter(config)
        val liveDistance =
            points.sumOf { p ->
                filter
                    .accept(
                        LocationFix(p.seq * 1_000_000_000L, p.latitude, p.longitude, p.altitudeMeters, p.accuracyMeters, 3.0),
                    ).distanceMeters
            }
        val valid = ChartRouteValidator.validate(tracking, config)
        val distance = RouteTimeline.of(valid.routePoints, valid.pauses, valid.segments).cumulativeDistances().last()
        assertEquals(6.0, liveDistance, 1e-6)
        assertEquals(liveDistance, distance, 1e-6)
        val series = ChartSeriesBuilder.build(ChartRuns.run(tracking)).series.getValue(Metric.PACE)
        assertEquals(1_000.0 / 3, series.raw.single().value, 1e-6)
        assertSame(points, tracking.routePoints)
        assertEquals(50.0, tracking.routePoints[1].longitude * PI / 180 * 6_371_000, 1e-6)
    }

    @Test
    fun `위치 점프와 정확도 불량 모두 페이스와 GAP 계산에서 제외한다`() {
        for (accuracy in listOf(5.0, 40.0)) {
            val points = (0L..120L).map { if (it == 20L) point(it, 1_000.0, accuracy) else point(it) }
            val tracking = data(points)
            val chart = ChartSeriesBuilder.build(ChartRuns.run(tracking), elevationProfile = profile())
            for (metric in listOf(Metric.PACE, Metric.GAP)) {
                val series = chart.series.getValue(metric)
                assertFalse(series.raw.any { it.at == start.plusSeconds(20) })
                assertTrue(series.raw.all { kotlin.math.abs(it.value - 1_000.0 / 3) < 1e-6 })
            }
            assertEquals(121, tracking.routePoints.size)
        }
    }

    @Test
    fun `유효 위치가 오래 없으면 공백으로 표시하고 복구 뒤 평균 창을 새로 시작한다`() {
        val points = (0L..40L).map { point(it, accuracy = if (it in 10L..25L) 40.0 else 5.0) }
        val valid = ChartRouteValidator.validate(data(points), config)
        val distance = RouteTimeline.of(valid.routePoints, valid.pauses, valid.segments).cumulativeDistances().last()
        // 0~9초 27m + 26~40초 42m. 공백 사이의 51m를 고도 거리축 등에도 더하지 않는다.
        assertEquals(69.0, distance, 1e-6)
        val series = ChartSeriesBuilder.build(ChartRuns.run(data(points))).series.getValue(Metric.PACE)
        assertEquals(listOf(TimeRange(start.plusSeconds(9), start.plusSeconds(26))), series.gaps)
        assertNull(series.valueAt(start.plusSeconds(20)))
        assertEquals(1_000.0 / 3, series.raw.single { it.at == start.plusSeconds(27) }.value, 1e-6)
    }

    @Test
    fun `기록된 신호와 앱 공백 뒤의 먼 위치는 새 기준으로 채택하고 사이 거리는 잇지 않는다`() {
        for (kind in listOf(TrackSegmentKind.SIGNAL_LOST, TrackSegmentKind.APP_GAP)) {
            val points = (0L..30L).map { point(it, if (it >= 20) 2_000.0 + (it - 20) * 3 else it * 3.0) }
            val tracking = data(points).copy(segments = listOf(ReportTracks.segment(0, start, kind, 10, 20)))
            val series = ChartSeriesBuilder.build(ChartRuns.run(tracking)).series.getValue(Metric.PACE)
            assertEquals(listOf(TimeRange(start.plusSeconds(10), start.plusSeconds(20))), series.gaps)
            assertEquals(1_000.0 / 3, series.raw.single { it.at == start.plusSeconds(21) }.value, 1e-6)
        }
    }

    @Test
    fun `일시정지와 멈춤 양쪽의 위치를 연결하거나 필터 기준점으로 섞지 않는다`() {
        for (stopped in listOf(false, true)) {
            val points = (0L..30L).map { point(it, if (it >= 20) 2_000.0 + (it - 20) * 3 else it * 3.0) }
            val tracking =
                if (stopped) {
                    data(points).copy(segments = listOf(ReportTracks.segment(0, start, TrackSegmentKind.STOPPED_EXCLUDED, 10, 20)))
                } else {
                    data(points).copy(pauses = listOf(Pause(start.plusSeconds(10), start.plusSeconds(20), PauseKind.MANUAL)))
                }
            val chart = ChartSeriesBuilder.build(ChartRuns.run(tracking))
            assertEquals(
                1_000.0 / 3,
                chart.series
                    .getValue(Metric.PACE)
                    .raw
                    .single { it.at == start.plusSeconds(21) }
                    .value,
                1e-6,
            )
            assertEquals(1, chart.bands.count { it.kind == BandKind.PAUSE })
            assertNull(chart.series.getValue(Metric.PACE).valueAt(start.plusSeconds(15)))
        }
    }

    @Test
    fun `정지 경계 시각의 측정이 없으면 그 사이 이동을 추측하지 않는다`() {
        val points = listOf(point(0), point(1), point(20, 2_000.0), point(21, 2_003.0))
        val tracking = data(points).copy(pauses = listOf(Pause(start.plusSeconds(5), start.plusSeconds(15), PauseKind.MANUAL)))
        val chart = ChartSeriesBuilder.build(ChartRuns.run(tracking))
        val series = chart.series.getValue(Metric.PACE)
        assertNull(series.valueAt(start.plusSeconds(17)))
        assertTrue(series.raw.all { kotlin.math.abs(it.value - 1_000.0 / 3) < 1e-6 })
        assertEquals(TimeRange(start.plusSeconds(1), start.plusSeconds(20)), series.gaps.single())
    }

    @Test
    fun `고도 거리축과 처음 1km 띠도 유효 경로를 쓰고 원본 요약 판정 센서는 유지한다`() {
        val points = (0L..600L).map { if (it == 200L) point(it, 3_000.0, 40.0) else point(it) }
        val run = ChartRuns.run(data(points))
        val original = run.copy()
        val slope = ElevationProfile("test", (0..200).map { ElevationPoint(it * 10.0, 50.0 + it) }, start)
        val chart = ChartSeriesBuilder.build(run, elevationProfile = slope)
        val firstKm = chart.bands.single { it.kind == BandKind.FIRST_KM }
        assertTrue(kotlin.math.abs(firstKm.end.toEpochMilli() - start.toEpochMilli() - 333_333L) <= 1)
        assertEquals(
            110.3,
            chart.series
                .getValue(Metric.ELEVATION)
                .raw
                .single { it.at == start.plusSeconds(201) }
                .value,
            1e-6,
        )
        assertEquals(original, run)
    }

    @Test
    fun `동일 역행 시각은 버리고 필터 설정을 공유하며 전부 불량한 경로는 값을 만들지 않는다`() {
        val points = listOf(point(0), point(1), point(2).copy(at = start.plusSeconds(1)), point(3))
        val series = ChartSeriesBuilder.build(ChartRuns.run(data(points))).series.getValue(Metric.PACE)
        assertEquals(listOf(start.plusSeconds(1), start.plusSeconds(3)), series.raw.map { it.at })
        val invalid = ChartSeriesBuilder.build(ChartRuns.run(data(points)), trackingConfig = config.copy(maxAccuracyMeters = 3.0))
        assertFalse(invalid.series.containsKey(Metric.PACE))
        val limit = ChartSeriesBuilder.build(ChartRuns.run(data((0L..5L).map { point(it, accuracy = 20.0) })))
        assertTrue(limit.series.containsKey(Metric.PACE))
    }
}
