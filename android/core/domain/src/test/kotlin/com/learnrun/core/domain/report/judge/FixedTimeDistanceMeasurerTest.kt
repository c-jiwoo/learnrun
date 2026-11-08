package com.learnrun.core.domain.report.judge

import com.learnrun.core.domain.model.run.Pause
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.TrackSegment
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.fixtures.report.ReportGoldenSamples.RUN_START
import com.learnrun.core.fixtures.report.ReportTracks
import com.learnrun.core.fixtures.report.ReportTracks.Leg
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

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
}
