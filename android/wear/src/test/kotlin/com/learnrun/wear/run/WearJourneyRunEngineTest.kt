package com.learnrun.wear.run

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.RunStartRequest
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.ReplayTrack
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WearJourneyRunEngineTest {
    @Test
    fun `목표 직후 일시정지와 재개를 해도 외부 tick에서 목표 도달을 한 번 알린다`() {
        val track = TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS)
        val probe = WearRunEngine(prep(JourneyKind.HOLD, Goal(Axis.DISTANCE, distanceMeters = 1000.0)), at, 0)
        probe.replay(track, to = 34)
        val before = probe.snapshot.distanceMeters
        probe.replay(track, from = 35, to = 35)
        val target = (before + probe.snapshot.distanceMeters) / 2
        for (resume in listOf(false, true)) {
            val engine = WearRunEngine(prep(JourneyKind.HOLD, Goal(Axis.DISTANCE, distanceMeters = target)), at, 0)
            engine.replay(track, to = 34)
            track.fixes.filter { it.elapsedRealtimeNanos / second == 35L }.forEach(engine::onLocation)
            engine.pause(35 * second)
            assertTrue(engine.snapshot.goalCompleted)
            if (resume) engine.resume(35 * second)
            assertTrue(engine.tick(35 * second).goalReached)
            assertFalse(engine.tick(36 * second).goalReached)
            val saved = engine.finish(36 * second, FinishReason.USER)
            assertEquals(true, saved.completed)
            assertEquals(at.plusSeconds(35), saved.goalCompletedAt)
        }
    }

    @Test
    fun `속도를 확인할 수 없는 거리 보류는 만료하고 정상 속도 뒤 새 거리만 확정한다`() {
        val base =
            TrackReplaySource.legs(
                ReplayStream.TRACK_400M_5LAPS,
                listOf(TrackReplaySource.Leg(70, 2.5, 0.0)),
                jitterMeters = 0.0,
                accuracyMeters = 1.0,
            )
        val fixes =
            base.fixes.map {
                if (it.elapsedRealtimeNanos / second in 31L..50L) it.copy(speedMps = null) else it
            }
        val track = ReplayTrack(base.stream, base.durationMs, fixes, base.steps, base.pressure, base.weather, base.expectedDistanceMeters)
        val engine = WearRunEngine(prep(JourneyKind.HOLD, Goal(Axis.DISTANCE, distanceMeters = 95.0)), at, 0)
        engine.replay(track, to = 32)
        val before = engine.current().maxContinuousDistanceMeters
        engine.replay(track, from = 33, to = 50)
        assertEquals(before, engine.current().maxContinuousDistanceMeters)
        engine.replay(track, from = 51, to = 51)
        assertFalse(engine.snapshot.goalCompleted)
        assertTrue(engine.current().maxContinuousDistanceMeters!! < 95.0)
        assertEquals(1, engine.replay(track, from = 52, to = 70))
    }

    @Test
    fun `멈춤 확정 지연의 GPS 잡음은 거리 버티기 완료와 최장값에 넣지 않는다`() {
        val base =
            TrackReplaySource.legs(
                ReplayStream.SIGNAL_WAIT_30S,
                listOf(TrackReplaySource.Leg(33, 2.5, 0.0), TrackReplaySource.Leg(20, 0.0, 0.0, spm = 0.0)),
                jitterMeters = 0.0,
                accuracyMeters = 1.0,
            )
        val fixes =
            base.fixes.map {
                val s = it.elapsedRealtimeNanos / second
                val jitter =
                    when {
                        s in 35L..39L -> (s - 34) * 5.0
                        s >= 40 -> 25.0
                        else -> 0.0
                    }
                it.copy(latitude = it.latitude + jitter / 111_320.0)
            }
        val track = ReplayTrack(base.stream, base.durationMs, fixes, base.steps, base.pressure, base.weather, base.expectedDistanceMeters)
        val engine = WearRunEngine(prep(JourneyKind.HOLD, Goal(Axis.DISTANCE, distanceMeters = 90.0)), at, 0)
        engine.replay(track, to = 34)
        val before = engine.current().maxContinuousDistanceMeters
        assertEquals(0, engine.replay(track, from = 35, to = 41))
        val saved = engine.finish(41 * second, FinishReason.USER)
        assertEquals(before, saved.maxContinuousDistanceMeters)
        assertEquals(false, saved.completed)
        assertNull(saved.goalCompletedAt)
    }

    @Test
    fun `목표를 처음 넘은 마지막 위치 직후 종료와 일시정지도 완료를 보존한다`() {
        val track = TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS)
        val probe = WearRunEngine(prep(JourneyKind.HOLD, Goal(Axis.DISTANCE, distanceMeters = 1000.0)), at, 0)
        probe.replay(track, to = 34)
        val before = probe.snapshot.distanceMeters
        probe.replay(track, from = 35, to = 35)
        val target = (before + probe.snapshot.distanceMeters) / 2
        for (pause in listOf(false, true)) {
            val engine = WearRunEngine(prep(JourneyKind.HOLD, Goal(Axis.DISTANCE, distanceMeters = target)), at, 0)
            engine.replay(track, to = 34)
            assertFalse(engine.snapshot.goalCompleted)
            track.fixes.filter { it.elapsedRealtimeNanos / second == 35L }.forEach(engine::onLocation)
            if (pause) engine.pause(35 * second)
            val saved = engine.finish(35 * second, FinishReason.USER)
            assertEquals(true, saved.completed)
            assertTrue(saved.maxContinuousDistanceMeters!! >= target)
            assertEquals(at.plusSeconds(35), saved.goalCompletedAt)
        }
    }

    @Test
    fun `거리 버티기는 직접 일시정지 전후 거리를 합치지 않는다`() {
        val engine = WearRunEngine(prep(JourneyKind.HOLD, Goal(Axis.DISTANCE, distanceMeters = 250.0)), at, 0)
        val track = TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS)
        engine.replay(track, to = 60)
        val best = engine.current().maxContinuousDistanceMeters
        engine.pause(60 * second)
        assertEquals(250.0, engine.snapshot.remainingMeters)
        engine.resume(61 * second)
        engine.replay(track, from = 62, to = 120)
        val saved = engine.finish(120 * second, FinishReason.USER)
        assertTrue(saved.distanceMeters > 250.0)
        assertEquals(false, saved.completed)
        assertTrue(saved.maxContinuousDistanceMeters!! >= best!!)
        assertTrue(saved.maxContinuousDistanceMeters!! < 250.0)
    }

    private val second = 1_000_000_000L
    private val at = TrackReplaySource.DEFAULT_START

    private fun prep(
        journey: JourneyKind,
        goal: Goal,
    ): WatchPrepEnvelope {
        val start = TrackingStarts.distance5Km(mode = RunMode.WATCH)
        val goals = start.goalSnapshot!!.copy(goal = goal)
        val snapshot =
            start.startSnapshot!!.copy(
                axis = goal.axis,
                journeyId = TrackingStarts.LADDER_ID,
                journeyKind = journey,
                stageRuleVersion = "stage-2.0.0",
                preparedGoalSnapshot = goals,
                targetDistanceMeters = goal.distanceMeters,
            )
        return WatchPrepEnvelope(RunStartRequest(start.copy(goalSnapshot = goals, startSnapshot = snapshot)), snapshot, at)
    }

    private fun WearRunEngine.replay(
        track: ReplayTrack,
        from: Int = 1,
        to: Int,
    ): Int {
        val fixes = track.fixes.groupBy { it.elapsedRealtimeNanos / second }
        var completed = 0
        for (s in from..to) {
            fixes[s.toLong()].orEmpty().forEach(::onLocation)
            if (tick(s * second).goalReached) completed++
        }
        return completed
    }

    @Test
    fun `늘리기는 거리를 먼저 채워도 고정 시간을 채워야 완료한다`() {
        val engine = WearRunEngine(prep(JourneyKind.EXTEND, Goal(Axis.DURATION, durationMs = 120_000, distanceMeters = 20.0)), at, 0)
        val track = TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS)
        assertEquals(0, engine.replay(track, to = 60))
        assertFalse(engine.snapshot.goalCompleted)
        assertEquals(60_000L, engine.snapshot.remainingMs)
        assertEquals(0.0, engine.snapshot.remainingMeters)
        assertEquals(1, engine.replay(track, from = 61, to = 130))
        val saved = engine.finish(130 * second, FinishReason.USER)
        assertEquals(true, saved.completed)
        assertEquals(at.plusSeconds(120), saved.goalCompletedAt)
    }

    @Test
    fun `줄이기는 총 거리로 완료하고 연속 시간과 거리를 기록하지 않는다`() {
        val engine = WearRunEngine(prep(JourneyKind.REDUCE, Goal(Axis.DISTANCE, distanceMeters = 80.0, targetTimeMs = 50_000)), at, 0)
        engine.replay(TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS), to = 60)
        val saved = engine.finish(60 * second, FinishReason.USER)
        assertTrue(engine.snapshot.goalCompleted)
        assertEquals(true, saved.completed)
        assertNull(saved.maxContinuousMovingMs)
        assertNull(saved.maxContinuousDistanceMeters)
        assertNull(engine.snapshot.remainingMs)
    }

    @Test
    fun `거리 버티기는 목표 도달을 한 번 알리고 완료 시각을 보존한다`() {
        val engine = WearRunEngine(prep(JourneyKind.HOLD, Goal(Axis.DISTANCE, distanceMeters = 80.0)), at, 0)
        val count = engine.replay(TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS), to = 60)
        assertEquals(1, count)
        assertEquals(0.0, engine.snapshot.remainingMeters)
        val goalAt = engine.current().goalCompletedAt
        engine.pause(60 * second)
        engine.resume(61 * second)
        val saved = engine.finish(62 * second, FinishReason.USER)
        assertEquals(true, saved.completed)
        assertTrue(saved.maxContinuousDistanceMeters!! >= 80.0)
        assertEquals(goalAt, saved.goalCompletedAt)
    }

    @Test
    fun `거리 버티기는 신호 대기 전후 거리를 이어서 완료하지 않는다`() {
        val engine = WearRunEngine(prep(JourneyKind.HOLD, Goal(Axis.DISTANCE, distanceMeters = 500.0)), at, 0)
        val track = TrackReplaySource.load(ReplayStream.SIGNAL_WAIT_30S)
        engine.replay(track, to = 140)
        val best = engine.current().maxContinuousDistanceMeters
        engine.replay(track, from = 141, to = 270)
        val saved = engine.finish(270 * second, FinishReason.USER)
        assertTrue(saved.distanceMeters > 500.0)
        assertFalse(engine.snapshot.goalCompleted)
        assertEquals(false, saved.completed)
        assertTrue(saved.maxContinuousDistanceMeters!! >= best!!)
        assertTrue(saved.maxContinuousDistanceMeters!! < 500.0)
    }

    @Test
    fun `중간 저장 복구는 최장 거리를 보존하고 앱 공백 뒤 현재 구간을 새로 센다`() {
        val prep = prep(JourneyKind.HOLD, Goal(Axis.DISTANCE, distanceMeters = 500.0))
        val first = WearRunEngine(prep, at, 0)
        val track = TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS)
        first.replay(track, to = 60)
        val checkpoint = first.checkpoint(60 * second)
        val best = first.current().maxContinuousDistanceMeters
        assertTrue(best!! > 0)
        val restored = WearRunEngine(prep, at, 60 * second, restored = WearRunEngine.Restored(first.current(), checkpoint, 60 * second))
        restored.markResumedAt(checkpoint.at.plusSeconds(30))
        assertEquals(500.0, restored.snapshot.remainingMeters)
        assertEquals(best, restored.current().maxContinuousDistanceMeters)
        restored.replay(track, from = 61, to = 80)
        assertTrue(restored.snapshot.remainingMeters!! > 400.0)
        assertEquals(best, restored.current().maxContinuousDistanceMeters)
    }
}
