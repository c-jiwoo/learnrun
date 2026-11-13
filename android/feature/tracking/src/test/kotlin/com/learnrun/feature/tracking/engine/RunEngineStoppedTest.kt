package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.Tracking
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

    // S15P31E104-569: 멈춘 채 일시정지하면 재개에서 멈춤 판정만 지워 구간이 열린 채 남고, 재개 뒤 달린 시간이 판정에서 빠졌다.
    private val runStopRun =
        TrackReplaySource.legs(
            ReplayStream.SIGNAL_WAIT_30S,
            listOf(
                TrackReplaySource.Leg(60, 2.5, 90.0),
                TrackReplaySource.Leg(30, 0.0, 90.0, spm = 0.0),
                TrackReplaySource.Leg(300, 2.5, 90.0),
                TrackReplaySource.Leg(30, 0.0, 90.0, spm = 0.0),
                TrackReplaySource.Leg(20, 2.5, 90.0),
            ),
            jitterMeters = 1.0,
        )

    private fun stoppedSegments(tracking: Tracking) = tracking.segments.filter { it.kind == TrackSegmentKind.STOPPED_EXCLUDED }

    @Test
    fun `멈춘 채 일시정지하면 멈춤 구간을 일시정지 시각에 닫고 재개 뒤 다시 멈추면 새 구간을 연다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()
            h.replay(runStopRun, toSecond = 80)
            assertTrue(h.events.contains(RunEvent.StoppedExcludedStarted))
            h.engine.pause()
            h.idle(10)
            h.engine.resume()
            h.replay(runStopRun, fromSecond = 91)
            h.engine.finish(FinishReason.USER)

            val tracking = h.store.finished.single()
            val pause = tracking.pauses.single()
            val stopped = stoppedSegments(tracking)
            assertEquals(pause.startedAt, stopped.first().endedAt)
            assertTrue(stopped.none { it.startedAt < pause.endedAt!! && it.endedAt!! > pause.startedAt }, "일시정지와 겹치면 안 된다")
            // 재개 뒤 신호 대기에서 새로 멈춘다. 재개 뒤 달린 5분은 판정에서 빠지지 않는다.
            assertEquals(2, stopped.size)
            val excludedMs = stopped.sumOf { Duration.between(it.startedAt, it.endedAt).toMillis() }
            assertTrue(excludedMs < 70_000, "판정 제외 ${excludedMs}ms")
        }

    @Test
    fun `멈춘 채 앱이 꺼졌다 이어 가면 멈춤 구간을 공백 시작 시각에 닫는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()
            h.replay(runStopRun, toSecond = 80)
            assertTrue(h.events.contains(RunEvent.StoppedExcludedStarted))
            val gapStart = h.clock.now()
            h.clock.advanceMs(10_000)
            h.engine.resumeAfterGap(10_000)
            h.replay(runStopRun, fromSecond = 91)
            h.engine.finish(FinishReason.USER)

            // 이어 간 뒤 신호 대기에서 새로 멈춘다. 공백 앞 멈춤은 공백 시작에서 끝난다.
            val stopped = stoppedSegments(h.store.finished.single())
            assertEquals(2, stopped.size)
            assertEquals(gapStart, stopped.first().endedAt)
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
