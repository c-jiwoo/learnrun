package com.learnrun.feature.tracking.ui

import com.learnrun.core.designsystem.component.RunMapDot
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.tracking.LiveGpsState
import com.learnrun.core.domain.tracking.LiveRouteCurrent
import com.learnrun.core.domain.tracking.LiveRoutePoint
import com.learnrun.core.domain.tracking.MetronomeView
import com.learnrun.core.domain.tracking.Remaining
import com.learnrun.core.domain.tracking.RunSessionSnapshot
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.fixtures.tracking.TrackingStarts
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// 017 T014: 지금 위치 표시(research 3절). 회색은 GPS 끊김에만, 주황은 정확도가 나쁠 때, 위치를 모르면 표시하지 않는다.
class RunMapDotTest {
    private val running =
        RunSessionSnapshot(
            runId = TrackingStarts.RUN_ID,
            kind = RunKind.MAINTENANCE,
            mode = RunMode.PHONE,
            state = RunSessionState.RUNNING,
            pauseKind = null,
            stopped = false,
            signalLost = false,
            elapsedMs = 61_000,
            movingMs = 61_000,
            distanceMeters = 1_234.0,
            currentPaceSecPerKm = 425.0,
            averagePaceSecPerKm = 431.4,
            paceState = null,
            targetPace = TrackingStarts.TARGET_PACE,
            cadenceSpm = 168.4,
            cadenceSource = CadenceSource.PHONE,
            heartRateBpm = null,
            remaining = Remaining.Time(24 * 60_000L),
            goalCompleted = false,
            currentSplitIndex = 1,
            firstKilometer = false,
            metronome = MetronomeView(false, 170),
            policyView = null,
        )
    private val point = LiveRoutePoint(37.5, 127.0, 5.0, 1_000L, null, null, weak = false)

    private fun current(
        gps: LiveGpsState,
        heading: Double? = 90.0,
    ) = LiveRouteCurrent(point, heading, gps)

    @Test
    fun `위치 권한이 없거나 위치 서비스가 꺼지면 표시하지 않는다`() {
        assertEquals(RunMapDot.NONE, runMapDot(running, current(LiveGpsState.AVAILABLE), locationLost = true))
    }

    @Test
    fun `준비 중이거나 첫 위치 전이면 찾는 중이다`() {
        assertEquals(RunMapDot.SEARCH, runMapDot(running.copy(state = RunSessionState.PREPARING), current(LiveGpsState.AVAILABLE)))
        assertEquals(RunMapDot.SEARCH, runMapDot(running, LiveRouteCurrent.SEARCH))
    }

    @Test
    fun `신호 불량은 회색 끊김, 정확도가 나쁜 점은 주황 약함이고 멈춤보다 먼저다`() {
        val paused = running.copy(state = RunSessionState.PAUSED, pauseKind = PauseKind.MANUAL)

        assertEquals(RunMapDot.LOST, runMapDot(running, current(LiveGpsState.LOST)))
        assertEquals(RunMapDot.WEAK, runMapDot(running, current(LiveGpsState.WEAK)))
        assertEquals(RunMapDot.LOST, runMapDot(paused, current(LiveGpsState.LOST)))
        assertEquals(RunMapDot.WEAK, runMapDot(running.copy(goalCompleted = true), current(LiveGpsState.WEAK)))
    }

    @Test
    fun `경로를 아직 못 받았으면 snapshot의 신호 불량을 회색 끊김으로 본다`() {
        assertEquals(RunMapDot.LOST, runMapDot(running.copy(signalLost = true), current = null))
        assertEquals(RunMapDot.RUN, runMapDot(running, current = null))
    }

    @Test
    fun `GPS가 정상이면 멈춤·자동 멈춤·목표 달성·달리는 중 순서다`() {
        val ok = current(LiveGpsState.AVAILABLE)

        assertEquals(RunMapDot.PAUSE, runMapDot(running.copy(state = RunSessionState.PAUSED, pauseKind = PauseKind.MANUAL), ok))
        assertEquals(RunMapDot.AUTO_PAUSE, runMapDot(running.copy(state = RunSessionState.PAUSED, pauseKind = PauseKind.AUTO), ok))
        assertEquals(RunMapDot.GOAL, runMapDot(running.copy(goalCompleted = true), ok))
        assertEquals(RunMapDot.RUN, runMapDot(running, ok))
    }

    @Test
    fun `진행 방향은 달리는 중·약함이고 방향이 있을 때만 그린다`() {
        assertTrue(runMapShowsHeading(RunMapDot.RUN, current(LiveGpsState.AVAILABLE)))
        assertFalse(runMapShowsHeading(RunMapDot.RUN, current(LiveGpsState.AVAILABLE, heading = null)))
        assertFalse(runMapShowsHeading(RunMapDot.PAUSE, current(LiveGpsState.AVAILABLE)))
        assertFalse(runMapShowsHeading(RunMapDot.RUN, current = null))
    }
}
