package com.learnrun.core.data.watch

import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.tracking.MetronomeView
import com.learnrun.core.domain.tracking.RunSessionSnapshot
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.domain.tracking.TrackingPhrases
import com.learnrun.core.domain.watch.WatchPaceCue
import com.learnrun.core.domain.watch.WatchPaceCueKind
import com.learnrun.core.fixtures.watch.WatchScenarios
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** S15P31E104-622: 휴대폰이 재생한 페이스 음성 안내를 휴대폰+워치 측정 중일 때만 워치 진동 신호로 바꾼다. */
class WatchPaceCueTest {
    private val runId = WatchScenarios.RUN_ID

    @Test
    fun `휴대폰+워치 측정 중이면 빠름 느림 범위 안을 각각의 진동 신호로 보낸다`() {
        val phoneWatch = snapshot(RunMode.PHONE_WATCH)

        assertEquals(WatchPaceCue(runId, WatchPaceCueKind.FAST), watchPaceCue(TrackingPhrases.FAST, runId, phoneWatch))
        assertEquals(WatchPaceCue(runId, WatchPaceCueKind.FAST), watchPaceCue(TrackingPhrases.FIRST_KM, runId, phoneWatch))
        assertEquals(WatchPaceCue(runId, WatchPaceCueKind.SLOW), watchPaceCue(TrackingPhrases.SLOW_EXIT, runId, phoneWatch))
        assertEquals(WatchPaceCue(runId, WatchPaceCueKind.IN_RANGE), watchPaceCue(TrackingPhrases.IN_RANGE, runId, phoneWatch))
        assertEquals(WatchPaceCue(runId, WatchPaceCueKind.IN_RANGE), watchPaceCue(TrackingPhrases.BACK_IN_RANGE, runId, phoneWatch))
    }

    @Test
    fun `페이스 외 안내는 보내지 않는다`() {
        val phoneWatch = snapshot(RunMode.PHONE_WATCH)

        assertNull(watchPaceCue(TrackingPhrases.SWAY, runId, phoneWatch))
        assertNull(watchPaceCue(TrackingPhrases.SPLIT_KM, runId, phoneWatch))
        assertNull(watchPaceCue(TrackingPhrases.GOAL_HALF, runId, phoneWatch))
    }

    @Test
    fun `휴대폰만이거나 워치와 측정 중이 아니면 보내지 않는다`() {
        assertNull(watchPaceCue(TrackingPhrases.FAST, runId, snapshot(RunMode.PHONE)))
        assertNull(watchPaceCue(TrackingPhrases.FAST, null, snapshot(RunMode.PHONE_WATCH)))
        assertNull(watchPaceCue(TrackingPhrases.FAST, WatchScenarios.OTHER_RUN_ID, snapshot(RunMode.PHONE_WATCH)))
        assertNull(watchPaceCue(TrackingPhrases.FAST, runId, null))
    }

    @Test
    fun `워치 연결이 끊겼으면 보내지 않는다`() {
        assertNull(watchPaceCue(TrackingPhrases.FAST, runId, snapshot(RunMode.PHONE_WATCH).copy(watchDisconnected = true)))
    }

    @Test
    fun `진동 신호는 코덱을 거쳐도 같다`() {
        val cue = WatchPaceCue(runId, WatchPaceCueKind.SLOW)

        assertEquals(cue, WatchMessageCodec.decode(checkNotNull(WatchMessageCodec.encode(cue))))
    }

    private fun snapshot(mode: RunMode) =
        RunSessionSnapshot(
            runId = runId,
            kind = RunKind.MAINTENANCE,
            mode = mode,
            state = RunSessionState.RUNNING,
            pauseKind = null,
            stopped = false,
            signalLost = false,
            elapsedMs = 60_000,
            movingMs = 60_000,
            distanceMeters = 150.0,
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
}
