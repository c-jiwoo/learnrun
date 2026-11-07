package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.ReplayTrack
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HoldDistanceSafetyTest {
    private fun request(
        distance: Double?,
        fallback: Double? = distance,
    ) = TrackingStarts.distance5Km().let {
        it.copy(
            goalSnapshot = it.goalSnapshot!!.copy(goal = Goal(Axis.DISTANCE, distanceMeters = distance)),
            startSnapshot =
                it.startSnapshot!!.copy(
                    journeyId = TrackingStarts.LADDER_ID,
                    journeyKind = JourneyKind.HOLD,
                    stageRuleVersion = "stage-2.0.0",
                    targetDistanceMeters = fallback,
                ),
        )
    }

    private fun jitterAtStop(): ReplayTrack {
        val base =
            TrackReplaySource.legs(
                ReplayStream.SIGNAL_WAIT_30S,
                listOf(TrackReplaySource.Leg(33, 2.5, 0.0), TrackReplaySource.Leg(20, 0.0, 0.0, spm = 0.0)),
                jitterMeters = 0.0,
                accuracyMeters = 1.0,
            )
        val fixes =
            base.fixes.map { fix ->
                val second = fix.elapsedRealtimeNanos / 1_000_000_000
                val jitter =
                    when {
                        second in 35L..39L -> (second - 34) * 5.0
                        second >= 40 -> 25.0
                        else -> 0.0
                    }
                fix.copy(latitude = fix.latitude + jitter / 111_320.0)
            }
        return ReplayTrack(base.stream, base.durationMs, fixes, base.steps, base.pressure, base.weather, base.expectedDistanceMeters)
    }

    @Test
    fun `목표 거리 누락을 우회해 시작해도 fallback 거리로 같은 연속 완료를 판단한다`() =
        runTest(UnconfinedTestDispatcher()) {
            // 정상 시작은 Goal 검증에서 거절하지만, 규칙 호출 자체도 fallback 사용 시 서로 일치해야 한다.
            val h = EngineHarness(request(null, fallback = 80.0), backgroundScope)
            h.engine.begin()
            h.replay(TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS), toSecond = 50)
            val snapshot = h.holder.snapshot.value!!
            assertTrue(snapshot.maxContinuousDistanceMeters!! >= 80.0)
            assertTrue(snapshot.goalCompleted)
            assertEquals(0.0, snapshot.remainingDistanceMeters)
            assertEquals(1, h.events.count { it == RunEvent.GoalCompleted })
            h.engine.finish(FinishReason.USER)
            assertEquals(
                true,
                h.store.finished
                    .single()
                    .completed,
            )
        }

    @Test
    fun `멈춤 후보와 확정 뒤의 채택된 GPS 흔들림은 연속 목표를 완료하지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(request(90.0), backgroundScope)
            val track = jitterAtStop()
            h.engine.begin()
            h.replay(track, toSecond = 34)
            val before =
                h.holder.snapshot.value!!
                    .maxContinuousDistanceMeters!!
            assertTrue(before < 90.0)
            for (second in 35L..41L) {
                h.replay(track, fromSecond = second, toSecond = second)
                assertFalse(
                    h.holder.snapshot.value!!
                        .goalCompleted,
                )
                assertEquals(0, h.events.count { it == RunEvent.GoalCompleted })
            }
            val stopped = h.holder.snapshot.value!!
            assertTrue(stopped.stopped)
            assertTrue(stopped.distanceMeters > 90.0)
            assertEquals(0.0, stopped.currentContinuousDistanceMeters)
            assertEquals(before, stopped.maxContinuousDistanceMeters)
            h.engine.finish(FinishReason.USER)
            val saved = h.store.finished.single()
            assertEquals(false, saved.completed)
            assertNull(saved.goalCompletedAt)
        }

    @Test
    fun `멈춤 전에 정상 달성한 거리와 완료 시각은 잡음과 휴식이 와도 유지한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(request(70.0), backgroundScope)
            h.engine.begin()
            h.replay(jitterAtStop(), toSecond = 41)
            assertTrue(
                h.holder.snapshot.value!!
                    .stopped,
            )
            assertTrue(
                h.holder.snapshot.value!!
                    .goalCompleted,
            )
            assertEquals(
                0.0,
                h.holder.snapshot.value!!
                    .currentContinuousDistanceMeters,
            )
            assertEquals(1, h.events.count { it == RunEvent.GoalCompleted })
            h.engine.finish(FinishReason.USER)
            val saved = h.store.finished.single()
            val stoppedSince = saved.segments.single { it.kind == TrackSegmentKind.STOPPED_EXCLUDED }.startedAt
            assertTrue(saved.goalCompletedAt!! < stoppedSince)
            assertEquals(true, saved.completed)
        }

    @Test
    fun `짧은 느림이 멈춤으로 확정되지 않으면 보류한 거리를 정상 구간에 반영한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val track =
                TrackReplaySource.legs(
                    ReplayStream.SIGNAL_WAIT_30S,
                    listOf(
                        TrackReplaySource.Leg(33, 2.5, 0.0),
                        TrackReplaySource.Leg(2, 0.0, 0.0, spm = 0.0),
                        TrackReplaySource.Leg(20, 2.5, 0.0),
                    ),
                    jitterMeters = 0.0,
                    accuracyMeters = 1.0,
                )
            val h = EngineHarness(request(110.0), backgroundScope)
            h.engine.begin()
            h.replay(track, toSecond = 55)
            assertFalse(h.events.any { it == RunEvent.StoppedExcludedStarted })
            assertEquals(
                h.holder.snapshot.value!!
                    .distanceMeters,
                h.holder.snapshot.value!!
                    .currentContinuousDistanceMeters,
            )
            assertTrue(
                h.holder.snapshot.value!!
                    .goalCompleted,
            )
            assertEquals(1, h.events.count { it == RunEvent.GoalCompleted })
        }

    @Test
    fun `멈춤 확정 전에 종료해도 후보 거리를 완료로 확정하지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(request(90.0), backgroundScope)
            h.engine.begin()
            h.replay(jitterAtStop(), toSecond = 37)
            assertFalse(
                h.holder.snapshot.value!!
                    .stopped,
            )
            assertTrue(
                h.holder.snapshot.value!!
                    .distanceMeters > 90.0,
            )
            h.engine.finish(FinishReason.USER)
            val saved = h.store.finished.single()
            assertEquals(false, saved.completed)
            assertNull(saved.goalCompletedAt)
            assertEquals(0, h.events.count { it == RunEvent.GoalCompleted })
        }

    @Test
    fun `확인 전 거리는 중간 저장과 앱 공백 복구의 최장 거리에 들어가지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val req = request(90.0)
            val h = EngineHarness(req, backgroundScope, config = TrackingRuleConfig.DEFAULT.copy(checkpointIntervalMs = 1_000))
            h.engine.begin()
            h.replay(jitterAtStop(), toSecond = 37)
            val session = h.store.row!!
            assertTrue(session.maxContinuousDistanceMeters!! < 90.0)
            assertNull(session.goalCompletedAt)
            val restored = EngineHarness(req, backgroundScope, session = session, clock = h.clock)
            restored.engine.resumeAfterGap(10_000)
            assertEquals(
                session.maxContinuousDistanceMeters,
                restored.holder.snapshot.value!!
                    .maxContinuousDistanceMeters,
            )
            assertEquals(
                0.0,
                restored.holder.snapshot.value!!
                    .currentContinuousDistanceMeters,
            )
            assertFalse(
                restored.holder.snapshot.value!!
                    .goalCompleted,
            )
        }

    @Test
    fun `신호 대기에서 거리 구간을 끝내고 재개한 거리를 앞 구간과 합치지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(request(500.0), backgroundScope)
            val track = TrackReplaySource.load(ReplayStream.SIGNAL_WAIT_30S)
            h.engine.begin()
            h.replay(track, toSecond = 140)
            val stopped = h.holder.snapshot.value!!
            assertTrue(stopped.stopped)
            assertEquals(0.0, stopped.currentContinuousDistanceMeters)
            val best = stopped.maxContinuousDistanceMeters!!
            assertTrue(best > 0.0)
            h.replay(track, fromSecond = 141, toSecond = 270)
            val after = h.holder.snapshot.value!!
            assertTrue(after.distanceMeters > 500.0)
            assertTrue(after.maxContinuousDistanceMeters!! < 500.0)
            assertTrue(after.maxContinuousDistanceMeters!! >= best)
            assertFalse(after.goalCompleted)
            assertEquals(1, h.events.count { it == RunEvent.StoppedExcludedStarted })
            assertEquals(1, h.events.count { it == RunEvent.StoppedExcludedEnded })
        }

    @Test
    fun `신호 불량으로 미채택한 점은 연속 거리를 더하거나 구간을 끊지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val base = TrackReplaySource.legs(ReplayStream.TUNNEL_60S, listOf(TrackReplaySource.Leg(300, 2.5, 0.0)), jitterMeters = 0.0)
            val fixes =
                base.fixes.map { fix ->
                    val second = fix.elapsedRealtimeNanos / 1_000_000_000
                    if (second in 120L..179L) fix.copy(accuracyMeters = 100.0) else fix
                }
            val track =
                ReplayTrack(base.stream, base.durationMs, fixes, base.steps, base.pressure, base.weather, base.expectedDistanceMeters)
            val h = EngineHarness(request(1000.0), backgroundScope)
            h.engine.begin()
            h.replay(track, toSecond = 119)
            val before =
                h.holder.snapshot.value!!
                    .currentContinuousDistanceMeters!!
            h.replay(track, fromSecond = 120, toSecond = 179)
            val lost = h.holder.snapshot.value!!
            assertTrue(lost.signalLost)
            assertEquals(before, lost.currentContinuousDistanceMeters)
            assertEquals(before, lost.maxContinuousDistanceMeters)
            h.replay(track, fromSecond = 180, toSecond = 182)
            val recovered = h.holder.snapshot.value!!
            assertFalse(recovered.signalLost)
            assertTrue(recovered.currentContinuousDistanceMeters!! - before in 0.0..10.0)
            assertFalse(h.events.any { it == RunEvent.StoppedExcludedStarted })
        }

    @Test
    fun `멈춤 기준보다 느려도 걷기 보호가 확인된 거리는 완료에 반영한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val track =
                TrackReplaySource.legs(
                    ReplayStream.SIGNAL_WAIT_30S,
                    listOf(TrackReplaySource.Leg(60, 0.35, 0.0)),
                    jitterMeters = 0.0,
                    accuracyMeters = 0.1,
                )
            val h = EngineHarness(request(10.0), backgroundScope)
            h.engine.begin()
            h.replay(track, toSecond = 60)
            assertFalse(h.events.any { it == RunEvent.StoppedExcludedStarted })
            assertTrue(
                h.holder.snapshot.value!!
                    .goalCompleted,
            )
            assertEquals(1, h.events.count { it == RunEvent.GoalCompleted })
            h.engine.finish(FinishReason.USER)
            assertEquals(
                true,
                h.store.finished
                    .single()
                    .completed,
            )
        }
}
