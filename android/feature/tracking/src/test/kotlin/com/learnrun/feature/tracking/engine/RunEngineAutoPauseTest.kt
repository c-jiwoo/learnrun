package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

// T072: 자동 일시정지 켜짐·꺼짐, 걷기 보호, 연속 구간, 일시정지 방치 알림·자동 종료(FR-029~032, FR-038).
@OptIn(ExperimentalCoroutinesApi::class)
class RunEngineAutoPauseTest {
    private val signalWait = TrackReplaySource.load(ReplayStream.SIGNAL_WAIT_30S)

    @Test
    fun `자동 일시정지가 켜져 있으면 신호 대기는 Pause(AUTO) 1개와 신호음 2회이고 이동 시간이 그만큼 준다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(autoPause = true), backgroundScope)
            h.engine.begin()
            h.replay(signalWait)
            h.engine.finish(FinishReason.USER)

            val tracking = h.store.finished.single()
            assertEquals(listOf(PauseKind.AUTO), tracking.pauses.map { it.kind })
            assertTrue(tracking.segments.none { it.kind == TrackSegmentKind.STOPPED_EXCLUDED })
            assertEquals(2, h.tones)
            val paused = Duration.between(tracking.pauses[0].startedAt, tracking.pauses[0].endedAt).toMillis()
            assertTrue(paused in 27_000L..31_000L, "일시정지 ${paused}ms")
            assertEquals((tracking.elapsedMs - paused).toDouble(), tracking.movingMs.toDouble(), 1_000.0)
        }

    @Test
    fun `자동 일시정지가 꺼져 있으면 경과 시간은 그대로 가고 STOPPED_EXCLUDED 1개다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(autoPause = false), backgroundScope)
            h.engine.begin()
            h.replay(signalWait)
            h.engine.finish(FinishReason.USER)

            val tracking = h.store.finished.single()
            assertEquals(emptyList<Any>(), tracking.pauses)
            assertEquals(1, tracking.segments.count { it.kind == TrackSegmentKind.STOPPED_EXCLUDED })
            assertEquals(0, h.tones)
        }

    @Test
    fun `4kmh로 2분 걸으면 일시정지가 0회다`() =
        runTest(UnconfinedTestDispatcher()) {
            val walk =
                TrackReplaySource.legs(
                    ReplayStream.SIGNAL_WAIT_30S,
                    listOf(TrackReplaySource.Leg(60, 2.5, 0.0), TrackReplaySource.Leg(120, 4.0 / 3.6, 0.0, spm = 110.0)),
                )
            val h = EngineHarness(TrackingStarts.maintenance25Min(autoPause = true), backgroundScope)
            h.engine.begin()
            h.replay(walk)

            assertTrue(h.events.none { it is RunEvent.Paused })
        }

    @Test
    fun `멈추면 연속 구간이 끊긴다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(autoPause = true), backgroundScope)
            h.engine.begin()
            h.replay(signalWait)
            h.engine.finish(FinishReason.USER)

            val tracking = h.store.finished.single()
            // 앞 120초와 뒤 120초 가운데 긴 쪽이 최대 연속이다.
            assertTrue(tracking.maxContinuousMovingMs!! in 110_000L..125_000L, "최대 연속 ${tracking.maxContinuousMovingMs}")
        }

    @Test
    fun `일시정지 30분이면 끝낼지 한 번 묻고 30분 더 지나면 일시정지 시작을 끝으로 자동 종료한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()
            h.replay(TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS), toSecond = 60)
            h.engine.pause()
            val pausedAt = h.store.row!!.pausedAt!!

            h.idle(30 * 60)
            assertEquals(1, h.pauseLongNotices)
            assertEquals(
                RunSessionState.PAUSED,
                h.holder.snapshot.value!!
                    .state,
            )
            h.idle(30 * 60)

            val tracking = h.store.finished.single()
            assertEquals(1, h.pauseLongNotices)
            assertEquals(TrackingEndReason.USER, tracking.trackingEndReason)
            assertEquals(pausedAt, tracking.endedAt)
            assertEquals(emptyList<Any>(), tracking.pauses)
            assertEquals(60_000L, tracking.elapsedMs)
            assertTrue(h.events.contains(RunEvent.Finishing(FinishReason.PAUSE_TIMEOUT)))
        }

    @Test
    fun `측정은 자동 일시정지가 켜져 있어도 일시정지하지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.firstAssessment(autoPause = true), backgroundScope, policy = RecordingPolicy())
            h.engine.begin()
            h.replay(signalWait)

            assertTrue(h.events.none { it is RunEvent.Paused })
            assertTrue(h.events.contains(RunEvent.StoppedExcludedStarted))
        }
}
