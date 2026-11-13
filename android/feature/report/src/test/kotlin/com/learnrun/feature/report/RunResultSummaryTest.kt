package com.learnrun.feature.report

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.run.Pause
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.TrackSegment
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.report.RunResultSummary
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class RunResultSummaryTest {
    private val start = ResultFixtures.STARTED_AT

    private fun segment(
        kind: TrackSegmentKind,
        from: Long,
        to: Long?,
    ) = TrackSegment(0, kind, start.plusSeconds(from), to?.let(start::plusSeconds), null, null, false)

    @Test
    fun `6분 이동 후 20초 멈추고 4분 이동하면 총 10분20초와 이동 10분을 구분한다`() {
        val tracking =
            ResultFixtures.tracking(movingMs = 600_000).copy(
                elapsedMs = 620_000,
                endedAt = start.plusSeconds(620),
                pauses = listOf(Pause(start.plusSeconds(360), start.plusSeconds(380), PauseKind.MANUAL)),
                segments = listOf(segment(TrackSegmentKind.STOPPED_EXCLUDED, 360, 380)),
                maxContinuousMovingMs = 600_000,
            )
        val base = ResultFixtures.record(axis = Axis.DURATION, tracking = tracking)
        val run =
            base.copy(
                start = base.start.copy(journeyKind = JourneyKind.EXTEND),
                goalSnapshot = base.goalSnapshot.copy(goal = Goal(Axis.DURATION, durationMs = 600_000)),
            )
        val summary = RunResultSummary.from(run)
        assertEquals(620_000L, summary.elapsedMs)
        assertEquals(20_000L, summary.restMs)
        assertEquals(600_000.0, summary.goal!!.actual)
        assertEquals(true, summary.goal!!.achieved)
    }

    @Test
    fun `앱 공백을 멈춤으로 추정하지 않고 열린 구간도 추정하지 않는다`() {
        val base = ResultFixtures.record(tracking = ResultFixtures.tracking(segments = listOf(segment(TrackSegmentKind.APP_GAP, 30, 60))))
        assertNull(RunResultSummary.from(base).restMs)
        val open = base.copy(tracking = base.tracking.copy(segments = listOf(segment(TrackSegmentKind.STOPPED_EXCLUDED, 30, null))))
        assertNull(RunResultSummary.from(open).restMs)
    }

    @Test
    fun `중첩 구간을 합치고 기록 밖 구간은 잘라낸다`() {
        val tracking =
            ResultFixtures.tracking(movingMs = 100_000).copy(
                pauses = listOf(Pause(start.minusSeconds(10), start.plusSeconds(30), PauseKind.MANUAL)),
                segments = listOf(segment(TrackSegmentKind.STOPPED_EXCLUDED, 20, 40), segment(TrackSegmentKind.STOPPED_EXCLUDED, 90, 110)),
            )
        assertEquals(50_000L, RunResultSummary.from(ResultFixtures.record(tracking = tracking)).restMs)
    }

    @Test
    fun `옛 시간 목표는 누적 이동으로 재판정하지 않고 당시 인정량과 실패를 유지한다`() {
        val base =
            ResultFixtures.record(
                axis = Axis.DURATION,
                tracking = ResultFixtures.tracking(movingMs = 1_200_000, completed = false).copy(maxContinuousMovingMs = 600_000),
            )
        val run = base.copy(goalSnapshot = base.goalSnapshot.copy(goal = Goal(Axis.DURATION, durationMs = 1_200_000)))
        assertEquals(600_000.0, RunResultSummary.from(run).goal!!.actual)
        assertEquals(false, RunResultSummary.from(run).goal!!.achieved)
        assertNull(RunResultSummary.from(run.copy(tracking = run.tracking.copy(maxContinuousMovingMs = null))).goal!!.actual)
    }

    @Test
    fun `거리 버티기는 총 거리가 아닌 저장된 인정 거리를 보여준다`() {
        val base =
            ResultFixtures.record(
                tracking = ResultFixtures.tracking(distanceMeters = 5_000.0).copy(maxContinuousDistanceMeters = 3_200.0),
            )
        val run = base.copy(start = base.start.copy(journeyKind = JourneyKind.HOLD))
        assertEquals(3_200.0, RunResultSummary.from(run).goal!!.actual)
    }
}
