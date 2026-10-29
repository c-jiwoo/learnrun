package com.learnrun.feature.tracking.ui

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.tracking.LiveRoute
import com.learnrun.core.domain.tracking.MetronomeView
import com.learnrun.core.domain.tracking.RunSessionSnapshot
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.fixtures.tracking.TrackingStarts
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.util.UUID

// 017 T035: 달리기 화면은 snapshot과 같은 run의 경로만 지도에 넘긴다.
class RunRouteOfRunTest {
    private val snapshot =
        RunSessionSnapshot(
            runId = TrackingStarts.RUN_ID,
            kind = RunKind.MAINTENANCE,
            mode = RunMode.PHONE,
            state = RunSessionState.RUNNING,
            pauseKind = null,
            stopped = false,
            signalLost = false,
            elapsedMs = 0,
            movingMs = 0,
            distanceMeters = 0.0,
            currentPaceSecPerKm = null,
            averagePaceSecPerKm = null,
            paceState = null,
            targetPace = null,
            cadenceSpm = null,
            cadenceSource = null,
            heartRateBpm = null,
            remaining = null,
            goalCompleted = false,
            currentSplitIndex = 0,
            firstKilometer = true,
            metronome = MetronomeView(false, 170),
            policyView = null,
        )

    @Test
    fun `같은 run의 경로만 넘긴다`() {
        val same = LiveRoute.empty(TrackingStarts.RUN_ID)
        val other = LiveRoute.empty(Id(UUID.fromString("00000000-0000-0000-0000-000000000099")))

        assertEquals(same, routeOfRun(snapshot, same))
        assertNull(routeOfRun(snapshot, other))
    }

    @Test
    fun `진행 중 달리기가 없거나 경로가 없으면 넘기지 않는다`() {
        assertNull(routeOfRun(null, LiveRoute.empty(TrackingStarts.RUN_ID)))
        assertNull(routeOfRun(snapshot, null))
    }
}
