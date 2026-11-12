package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.Remaining
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class JourneyRunEngineTest {
    private val track = TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS)

    private fun request(
        kind: JourneyKind,
        goal: Goal,
    ) = TrackingStarts.distance5Km().let {
        it.copy(
            goalSnapshot = it.goalSnapshot!!.copy(goal = goal),
            startSnapshot =
                it.startSnapshot!!.copy(
                    axis = goal.axis,
                    journeyId = TrackingStarts.LADDER_ID,
                    journeyKind = kind,
                    stageRuleVersion = "stage-2.0.0",
                    targetDistanceMeters = goal.distanceMeters,
                ),
        )
    }

    @Test
    fun `늘리기는 거리보다 시간을 먼저 채워도 완료하고 남은 거리는 별도로 보인다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h =
                EngineHarness(
                    request(JourneyKind.EXTEND, Goal(Axis.DURATION, durationMs = 60_000, distanceMeters = 5000.0)),
                    backgroundScope,
                    policy = KeepRecordingStagePolicy,
                )
            h.engine.begin()
            h.replay(track, toSecond = 60)
            val s = h.holder.snapshot.value!!
            assertTrue(s.goalCompleted)
            assertEquals(Remaining.Time(0), s.remaining)
            assertEquals(5000.0 - s.distanceMeters, s.remainingDistanceMeters!!, 0.001)
            h.engine.finish(FinishReason.USER)
            assertEquals(
                true,
                h.store.finished
                    .single()
                    .completed,
            )
            assertEquals(
                TrackReplaySource.DEFAULT_START.plusSeconds(60),
                h.store.finished
                    .single()
                    .goalCompletedAt,
            )
            assertEquals(1, h.events.count { it == RunEvent.GoalCompleted })
        }

    @Test
    fun `늘리기는 고정 시간을 채운 순간 거리가 모자라도 GOAL로 자동 종료한다`() =
        runTest(UnconfinedTestDispatcher()) {
            // 목표 거리는 완료 조건이 아니라 009 통과 조건이다(FR-039). 종료 시점까지의 거리로 통과를 판정한다.
            val h =
                EngineHarness(
                    request(JourneyKind.EXTEND, Goal(Axis.DURATION, durationMs = 60_000, distanceMeters = 5000.0)),
                    backgroundScope,
                )
            h.engine.begin()

            h.replay(track, toSecond = 120)

            assertTrue(h.engine.finished)
            val tracking = h.store.finished.single()
            assertEquals(TrackingEndReason.GOAL, tracking.trackingEndReason)
            assertEquals(true, tracking.completed)
            assertEquals(true, tracking.durationGoalAchieved)
            assertEquals(TrackReplaySource.DEFAULT_START.plusSeconds(60), tracking.goalCompletedAt)
            assertTrue(tracking.distanceMeters < 5000.0)
        }

    @Test
    fun `거리 버티기는 연속 거리를 채운 순간 GOAL로 자동 종료한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(request(JourneyKind.HOLD, Goal(Axis.DISTANCE, distanceMeters = 80.0)), backgroundScope)
            h.engine.begin()

            h.replay(track, toSecond = 120)

            assertTrue(h.engine.finished)
            val tracking = h.store.finished.single()
            assertEquals(TrackingEndReason.GOAL, tracking.trackingEndReason)
            assertEquals(true, tracking.completed)
            assertTrue(tracking.maxContinuousDistanceMeters!! >= 80.0)
            assertNotNull(tracking.goalCompletedAt)
            assertEquals(1, h.events.count { it == RunEvent.GoalCompleted })
        }

    @Test
    fun `늘리기는 거리를 먼저 채워도 시간이 남으면 완료하지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h =
                EngineHarness(request(JourneyKind.EXTEND, Goal(Axis.DURATION, durationMs = 60_000, distanceMeters = 10.0)), backgroundScope)
            h.engine.begin()
            h.replay(track, toSecond = 30)
            assertFalse(
                h.holder.snapshot.value!!
                    .goalCompleted,
            )
            assertEquals(
                0.0,
                h.holder.snapshot.value!!
                    .remainingDistanceMeters,
            )
        }

    @Test
    fun `시간 버티기는 멈춤이 감지돼도 남은 시간이 고정값으로 돌아가지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            // 2026-11-12: 멈추면 처음부터 다시 세던 규칙을 없앴다. 30초 안에 다시 달리면 이어 센다(FR-038·FR-044).
            val h = EngineHarness(request(JourneyKind.HOLD, Goal(Axis.DURATION, durationMs = 300_000)), backgroundScope)
            h.engine.begin()
            h.replay(TrackReplaySource.load(ReplayStream.SIGNAL_WAIT_30S), toSecond = 140)
            val s = h.holder.snapshot.value!!
            assertTrue(s.stopped)
            assertFalse(s.goalCompleted)
            // 120초를 달리고 멈췄다. 멈춘 동안 남은 시간은 3분 근처에 머문다.
            assertTrue((s.remaining as Remaining.Time).ms in 178_000L..182_000L, s.remaining.toString())
            assertEquals(s.maxContinuousMs, s.currentContinuousMs)
            assertNotNull(s.restRemainingMs)
        }

    @Test
    fun `거리 버티기는 목표를 채운 순간 한 번만 완료를 알리고 이후 휴식에도 완료 시각을 유지한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h =
                EngineHarness(
                    request(JourneyKind.HOLD, Goal(Axis.DISTANCE, distanceMeters = 80.0)),
                    backgroundScope,
                    policy = KeepRecordingStagePolicy,
                )
            h.engine.begin()
            h.replay(track, toSecond = 20)
            assertFalse(
                h.holder.snapshot.value!!
                    .goalCompleted,
            )
            assertEquals(0, h.events.count { it == RunEvent.GoalCompleted })

            var reachedAt: Instant? = null
            for (second in 21L..60L) {
                h.replay(track, fromSecond = second, toSecond = second)
                val snapshot = h.holder.snapshot.value!!
                if (reachedAt == null && snapshot.distanceMeters >= 80.0) {
                    reachedAt = TrackReplaySource.DEFAULT_START.plusSeconds(second)
                    assertTrue(snapshot.goalCompleted)
                    assertEquals(Remaining.Distance(0.0), snapshot.remaining)
                    assertEquals(0.0, snapshot.remainingDistanceMeters)
                    assertEquals(1, h.events.count { it == RunEvent.GoalCompleted })
                }
            }
            assertNotNull(reachedAt)

            h.engine.pause()
            h.engine.resume()
            h.replay(track, fromSecond = 61, toSecond = 80)
            val snapshot = h.holder.snapshot.value!!
            assertTrue(snapshot.goalCompleted)
            assertEquals(Remaining.Distance(0.0), snapshot.remaining)
            assertEquals(0.0, snapshot.remainingDistanceMeters)
            assertEquals(1, h.events.count { it == RunEvent.GoalCompleted })

            h.engine.finish(FinishReason.USER)
            val tracking = h.store.finished.single()
            assertEquals(true, tracking.completed)
            assertEquals(reachedAt, tracking.goalCompletedAt)
            assertEquals(1, h.events.count { it == RunEvent.GoalCompleted })
        }

    @Test
    fun `거리 버티기는 30초 안에 재개하면 일시정지 전후 거리를 이어 세어 완료한다`() =
        runTest(UnconfinedTestDispatcher()) {
            // 2026-11-12: 일시정지에서 연속 구간을 끊지 않는다. 30초를 넘기면 FR-044로 자동 종료한다.
            val h = EngineHarness(request(JourneyKind.HOLD, Goal(Axis.DISTANCE, distanceMeters = 80.0)), backgroundScope)
            h.engine.begin()
            h.replay(track, toSecond = 20)
            val before = h.holder.snapshot.value!!
            assertTrue(before.currentContinuousDistanceMeters!! in 1.0..79.9)
            h.engine.pause()
            assertEquals(
                before.currentContinuousDistanceMeters,
                h.holder.snapshot.value!!
                    .currentContinuousDistanceMeters,
            )
            h.engine.resume()
            h.replay(track, fromSecond = 21, toSecond = 40)

            assertTrue(h.engine.finished)
            val tracking = h.store.finished.single()
            assertEquals(TrackingEndReason.GOAL, tracking.trackingEndReason)
            assertEquals(true, tracking.completed)
            assertTrue(tracking.maxContinuousDistanceMeters!! >= 80.0)
        }

    @Test
    fun `거리 버티기 중간 저장과 복원은 최장 거리를 보존하고 30초를 넘는 앱 공백에서 새 구간을 센다`() =
        runTest(UnconfinedTestDispatcher()) {
            val req = request(JourneyKind.HOLD, Goal(Axis.DISTANCE, distanceMeters = 80.0))
            val h = EngineHarness(req, backgroundScope)
            h.engine.begin()
            h.replay(track, toSecond = 20)
            val saved = h.store.row!!
            val best =
                h.holder.snapshot.value!!
                    .maxContinuousDistanceMeters
            assertEquals(best, saved.maxContinuousDistanceMeters)
            assertEquals(
                best,
                h.store.checkpoints
                    .last()
                    .second!!
                    .maxContinuousDistanceMeters,
            )
            val restored = EngineHarness(req, backgroundScope, session = saved, clock = h.clock)
            restored.engine.resumeAfterGap(31_000)
            val s = restored.holder.snapshot.value!!
            assertEquals(best, s.maxContinuousDistanceMeters)
            assertEquals(0.0, s.currentContinuousDistanceMeters)
            assertEquals(Remaining.Distance(80.0), s.remaining)
        }
}
