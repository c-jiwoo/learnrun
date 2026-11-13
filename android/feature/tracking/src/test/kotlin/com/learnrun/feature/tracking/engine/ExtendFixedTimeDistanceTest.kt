package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.domain.report.judge.FixedTimeDistanceMeasurer
import com.learnrun.core.domain.report.judge.ReportJudgementEngine
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

/**
 * S15P31E104-547: 늘리기 여정이 목표 시간에 GOAL로 자동 종료되면 009 판정이 고정 시간 안 거리를 반드시 만든다.
 * 실기기에서는 GPS 점이 tick보다 앞서 들어와 마지막 점(599.7초)이 고정 시간(600초) 전에 찍히고, 다음 점이 오기 전에 기록이 끝났다.
 * 점이 들어오는 시각을 tick보다 0~0.9초 앞당겨 같은 상황을 만든다.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ExtendFixedTimeDistanceTest {
    private val track = TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS)

    // 7:00/km 트랙이라 5분이면 약 714m다.
    private val goal = Goal(Axis.DURATION, durationMs = FIXED_MS, distanceMeters = 650.0)

    private fun request() =
        TrackingStarts
            .stage(
                goal,
                RunKind.CHALLENGE,
                TrackReplaySource.DEFAULT_START,
                TrackingStarts.RUN_ID,
                TrackingStarts.TARGET_PACE,
                RunMode.PHONE,
                emptyList(),
            ).let { it.copy(startSnapshot = it.startSnapshot!!.copy(journeyKind = JourneyKind.EXTEND)) }

    @Test
    fun `GPS 점이 tick과 어긋나도 늘리기 자동 종료 기록은 고정 시간 안 거리를 만들고 통과한다`() {
        val withoutEndedAt =
            OFFSETS_MS.map { offset ->
                val outcome = runAndJudge(offset)
                val tracking = outcome.tracking
                assertEquals(TrackingEndReason.GOAL, tracking.trackingEndReason, "offset=$offset")
                assertEquals(true, tracking.completed, "offset=$offset")

                val fixed = outcome.result.fixedTimeDistanceMeasurement
                assertNotNull(fixed, "offset=$offset")
                assertEquals(FIXED_MS, fixed!!.fixedDurationMs)
                // 001 RunRecord 검증과 같은 조건이다.
                assertTrue(fixed.fixedDurationMs <= tracking.movingMs, "offset=$offset")
                assertTrue(fixed.distanceMeters <= tracking.distanceMeters, "offset=$offset")
                assertTrue(!fixed.reachedAt.isAfter(tracking.endedAt), "offset=$offset")
                assertEquals(true, outcome.result.passed, "offset=$offset")

                FixedTimeDistanceMeasurer().measure(
                    outcome.startedAt,
                    tracking.routePoints,
                    tracking.pauses,
                    tracking.segments,
                    FIXED_MS,
                )
            }
        // 종료 시각을 넘기지 않으면 실기기처럼 값이 비는 경우가 실제로 생겨야 이 테스트가 버그를 재현한 것이다.
        assertTrue(withoutEndedAt.any { it == null }, "마지막 GPS 점이 고정 시간 전에 찍히는 경우가 없다")
    }

    private class Outcome(
        val tracking: com.learnrun.core.domain.model.run.Tracking,
        val result: com.learnrun.core.domain.report.ReportResult,
        val startedAt: Instant,
    )

    private fun runAndJudge(offsetMs: Long): Outcome {
        lateinit var outcome: Outcome
        runTest(UnconfinedTestDispatcher()) {
            val req = request()
            val h = EngineHarness(req, backgroundScope)
            h.engine.begin()
            replayEarly(h, offsetMs)

            assertTrue(h.engine.finished, "offset=$offsetMs")
            val tracking = h.store.finished.single()
            val result =
                ReportJudgementEngine(h.clock).evaluate(
                    req.startSnapshot!!,
                    TrackingResult(tracking),
                    fatigue = null,
                    elevation = null,
                    kind = RunKind.CHALLENGE,
                    startedAt = h.context.startedAt,
                    goal = goal,
                )
            outcome = Outcome(tracking, result, h.context.startedAt)
        }
        return outcome
    }

    /** 초 s의 tick 전에 그 초 점을 [offsetMs]만큼 앞선 시각에 넣는다. 점 시각도 같이 앞당긴다. */
    private suspend fun replayEarly(
        h: EngineHarness,
        offsetMs: Long,
    ) {
        val shift = offsetMs * 1_000_000
        val fixes = track.fixes.groupBy { it.elapsedRealtimeNanos / EngineHarness.SECOND }
        for (second in 1..track.durationMs / 1_000) {
            fixes[second].orEmpty().forEach { fix ->
                val at = fix.elapsedRealtimeNanos - shift
                h.clock.advanceTo(at)
                h.engine.onLocation(fix.copy(elapsedRealtimeNanos = at))
            }
            h.clock.advanceTo(second * EngineHarness.SECOND)
            if (h.engine.finished) return
            h.engine.tick()
            if (h.engine.finished) return
        }
    }

    private companion object {
        const val FIXED_MS = 300_000L
        val OFFSETS_MS = listOf(0L, 100L, 300L, 500L, 700L, 900L)
    }
}
