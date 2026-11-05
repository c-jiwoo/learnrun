package com.learnrun.feature.tracking.engine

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

// T072: 멈춤(판정 제외), 걷기 보호, 연속 구간, 일시정지 방치 알림·자동 종료(FR-031·032, FR-038).
// 자동 일시정지는 2026-11-06에 뺐다. 멈추면 시계는 그대로 가고 STOPPED_EXCLUDED 구간만 남는다.
@OptIn(ExperimentalCoroutinesApi::class)
class RunEngineStoppedTest {
    private val signalWait = TrackReplaySource.load(ReplayStream.SIGNAL_WAIT_30S)

    @Test
    fun `신호 대기로 멈추면 경과 시간은 그대로 가고 일시정지 없이 STOPPED_EXCLUDED 1개다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()
            h.replay(signalWait)
            h.engine.finish(FinishReason.USER)

            val tracking = h.store.finished.single()
            assertEquals(emptyList<Any>(), tracking.pauses)
            assertEquals(1, tracking.segments.count { it.kind == TrackSegmentKind.STOPPED_EXCLUDED })
            assertTrue(h.events.none { it is RunEvent.Paused })
            assertTrue(h.events.contains(RunEvent.StoppedExcludedStarted))
            assertTrue(h.events.contains(RunEvent.StoppedExcludedEnded))
        }

    @Test
    fun `멈춤은 중간 저장 행에서 RUNNING이고 일시정지 종류가 없다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()
            var checked = false
            h.replay(signalWait) {
                if (!checked && h.events.contains(RunEvent.StoppedExcludedStarted) && h.store.row != null) {
                    assertEquals(RunSessionState.RUNNING, h.store.row!!.state)
                    assertEquals(null, h.store.row!!.pauseKind)
                    checked = true
                }
            }
            assertTrue(checked)
        }

    @Test
    fun `4kmh로 2분 걸으면 멈춤이 0회다`() =
        runTest(UnconfinedTestDispatcher()) {
            val walk =
                TrackReplaySource.legs(
                    ReplayStream.SIGNAL_WAIT_30S,
                    listOf(TrackReplaySource.Leg(60, 2.5, 0.0), TrackReplaySource.Leg(120, 4.0 / 3.6, 0.0, spm = 110.0)),
                )
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()
            h.replay(walk)

            assertTrue(h.events.none { it == RunEvent.StoppedExcludedStarted })
            assertTrue(h.events.none { it is RunEvent.Paused })
        }

    @Test
    fun `멈추면 연속 구간이 끊긴다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()
            h.replay(signalWait)
            h.engine.finish(FinishReason.USER)

            val tracking = h.store.finished.single()
            // 앞 120초와 뒤 120초 가운데 긴 쪽이 최대 연속이다.
            assertTrue(tracking.maxContinuousMovingMs!! in 110_000L..125_000L, "최대 연속 ${tracking.maxContinuousMovingMs}")
            assertTrue(tracking.maxContinuousMovingMs!! <= tracking.movingMs)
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
            assertEquals(TrackingEndReason.PAUSE_TIMEOUT, tracking.trackingEndReason)
            assertEquals(pausedAt, tracking.endedAt)
            assertEquals(emptyList<Any>(), tracking.pauses)
            assertEquals(60_000L, tracking.elapsedMs)
            assertTrue(h.events.contains(RunEvent.Finishing(FinishReason.PAUSE_TIMEOUT)))
            // 이미 끝난 달리기를 두고 끝낼지 묻는 알림이 남지 않는다.
            assertEquals(1, h.pauseLongDismissals)
        }

    @Test
    fun `일시정지 30분 알림 뒤 재개하면 알림을 지운다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()
            h.replay(TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS), toSecond = 60)
            h.engine.pause()
            h.idle(30 * 60)
            assertEquals(1, h.pauseLongNotices)
            assertEquals(0, h.pauseLongDismissals)

            h.engine.resume()
            assertEquals(1, h.pauseLongDismissals)
            h.engine.finish(FinishReason.USER)
            assertEquals(1, h.pauseLongDismissals)
        }

    @Test
    fun `알림을 띄우지 않았으면 재개·종료 때 지우지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()
            h.replay(TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS), toSecond = 60)
            h.engine.pause()
            h.idle(60)
            h.engine.resume()
            h.engine.finish(FinishReason.USER)
            assertEquals(0, h.pauseLongDismissals)
        }

    @Test
    fun `측정도 멈추면 일시정지하지 않고 STOPPED_EXCLUDED 구간을 연다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.firstAssessment(), backgroundScope, policy = RecordingPolicy())
            h.engine.begin()
            h.replay(signalWait)

            assertTrue(h.events.none { it is RunEvent.Paused })
            assertTrue(h.events.contains(RunEvent.StoppedExcludedStarted))
        }
}
