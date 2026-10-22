package com.learnrun.core.domain.interval

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.tracking.EmptyPolicyState
import com.learnrun.core.domain.tracking.EngineTick
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.GuidanceSource
import com.learnrun.core.domain.tracking.NoPolicyInput
import com.learnrun.core.domain.tracking.PaceCue
import com.learnrun.core.domain.tracking.PolicyState
import com.learnrun.core.fixtures.interval.IntervalSamples
import com.learnrun.core.fixtures.tracking.FakeRunEngine
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T016: 일시정지 동안 구간 남은 시간이 멈추고(FR-011), 회복 구간 걷기에 페이스 안내가 없으며(FR-010),
// 직렬화한 policyState로 복구하면 같은 구간·남은 시간에서 이어진다(006 run_sessions.policyState).
class IntervalPolicyRecoveryTest {
    private val plan = IntervalSamples.plan(IntervalSamples.USER_A)
    private val start: RunStartSnapshot =
        TrackingStarts.snapshot(
            TrackingStarts.RUN_ID,
            TrackReplaySource.DEFAULT_START,
            Axis.DURATION,
            null,
            TrackingStarts.LADDER_ID,
            IntervalSamples.STAGE_PACE,
            autoPause = false,
        )

    private fun engine() = FakeRunEngine(start, RunKind.INTERVAL, IntervalPolicy, plan).also { it.begin() }

    private fun FakeRunEngine.view(): IntervalView = decisions.last().view as IntervalView

    @Test
    fun `빠른 구간 20초에 40초 일시정지 뒤 재개하면 남은 40초부터 이어진다`() {
        val engine = engine()
        engine.advanceSeconds(320)
        assertEquals(40_000L, engine.view().remainingMs)

        engine.pause(PauseKind.MANUAL)
        assertEquals(40_000L, engine.view().remainingMs)
        engine.advanceSeconds(40)
        assertEquals(40_000L, engine.view().remainingMs)
        assertEquals(SegmentKind.FAST, engine.view().kind)

        engine.resume()
        assertEquals(40_000L, engine.view().remainingMs)
        engine.advanceSeconds(1)
        assertEquals(39_000L, engine.view().remainingMs)

        // 이동 시간 기준이라 회복 전환도 40초 늦게 온다.
        engine.advanceSeconds(38)
        assertEquals(SegmentKind.FAST, engine.view().kind)
        engine.advanceSeconds(1)
        assertEquals(SegmentKind.RECOVERY, engine.view().kind)
        assertEquals(IntervalPhrases.RECOVERY, engine.voiceRequests.last().phraseKey)
    }

    @Test
    fun `일시정지가 있었던 빠른 구간도 그대로 판정하고 실제 시작·끝은 벽시계로 남는다`() {
        val engine = engine()
        engine.advanceSeconds(300)
        engine.speedMps = 1_000.0 / 400
        engine.advanceSeconds(20)
        engine.pause(PauseKind.MANUAL)
        engine.advanceSeconds(40)
        engine.resume()
        engine.advanceSeconds(40)
        val fast = requireNotNull(engine.finish().tracking.intervals)[1]
        assertEquals(60_000L, fast.movingMs)
        assertEquals(TrackReplaySource.DEFAULT_START.plusSeconds(400), fast.endedAt)
        assertEquals(false, fast.excluded)
        // Fake는 tracking.pauses를 남기지 않아 SegmentJudge가 벽시계 100초를 보지만, 페이스는 이동한 60초만 있다.
        assertNotNull(fast.inRangeTimeRatio)
    }

    @Test
    fun `회복 구간을 4km-h로 걸으면 페이스 안내가 꺼져 있고 페이스 안내 요청이 없다`() {
        val engine = engine()
        engine.advanceSeconds(360)
        engine.speedMps = 4.0 / 3.6
        val before = engine.voiceRequests.size
        val decisionsBefore = engine.decisions.size
        engine.advanceSeconds(100)

        val during = engine.decisions.drop(decisionsBefore)
        assertTrue(during.all { (it.view as IntervalView).kind == SegmentKind.RECOVERY })
        assertTrue(during.all { it.targetPace == null && it.paceCues == emptySet<PaceCue>() })
        val requests = engine.voiceRequests.drop(before)
        assertTrue(requests.none { it.source == GuidanceSource.TRACKING })
        assertEquals(emptyList<String>(), requests.map { it.phraseKey })
    }

    @Test
    fun `직렬화한 policyState로 복구하면 같은 구간과 남은 시간, 구성 입력 없이도 된다`() {
        val engine = engine()
        engine.speedMps = 1_000.0 / 400
        engine.advanceSeconds(320)
        val state = engine.decisions.last().state
        val text = requireNotNull(IntervalPolicy.encodeState(state))

        // 006 복구(RunSessionControllerImpl·RunRecovery)는 policyInput 없이 decodeState를 부른다.
        listOf(NoPolicyInput, plan).forEach { input ->
            val restored = IntervalPolicy.decodeState(text, input, start)
            assertEquals(state, restored)
            val next = tick(movingMs = 321_000, at = engine.now().plusSeconds(1))
            val original = IntervalPolicy.onTick(state, next)
            val resumed = IntervalPolicy.onTick(restored, next)
            assertEquals(original.view, resumed.view)
            assertEquals(39_000L, (resumed.view as IntervalView).remainingMs)
            assertEquals(SegmentKind.FAST, (resumed.view as IntervalView).kind)
            assertEquals(original.wakeAtMovingMs, resumed.wakeAtMovingMs)
        }

        // 복구한 상태로 끝내도 같은 구간 결과가 나온다(이미 모은 페이스 초 포함).
        val tracking = Tracking.empty().copy(endedAt = engine.now(), movingMs = 320_000, distanceMeters = 0.0)
        assertEquals(
            IntervalPolicy.finalize(state, tracking, FinishReason.APP_EXIT),
            IntervalPolicy.finalize(IntervalPolicy.decodeState(text, NoPolicyInput, start), tracking, FinishReason.APP_EXIT),
        )
    }

    @Test
    fun `복구해도 워밍업 안내를 다시 하지 않는다`() {
        val engine = engine()
        engine.advanceSeconds(100)
        val text = IntervalPolicy.encodeState(engine.decisions.last().state)
        val restored = IntervalPolicy.decodeState(text, NoPolicyInput, start)
        val decision =
            IntervalPolicy.onEvent(
                restored,
                com.learnrun.core.domain.tracking.RunEvent
                    .Started(start.runId),
            )
        assertEquals(emptyList<String>(), decision.voice.map { it.phraseKey })
        assertEquals(200_000L, (decision.view as IntervalView).remainingMs)
    }

    @Test
    fun `저장 값이 없거나 깨졌으면 구성 입력으로 처음부터, 구성도 없으면 빈 상태`() {
        assertEquals(IntervalPolicy.initialState(plan, start), IntervalPolicy.decodeState(null, plan, start))
        assertEquals(IntervalPolicy.initialState(plan, start), IntervalPolicy.decodeState("{깨진", plan, start))
        val empty: PolicyState = IntervalPolicy.decodeState("{깨진", NoPolicyInput, start)
        assertEquals(EmptyPolicyState, empty)
        // 빈 상태로도 엔진을 멈추지 않고 안내만 끈다.
        val decision = IntervalPolicy.onTick(empty, tick(movingMs = 1_000, at = TrackReplaySource.DEFAULT_START.plusSeconds(1)))
        assertNull(decision.view)
        assertNull(decision.targetPace)
        val tracking = Tracking.empty()
        assertEquals(tracking, IntervalPolicy.finalize(empty, tracking, FinishReason.APP_EXIT).tracking)
    }

    private fun tick(
        movingMs: Long,
        at: java.time.Instant,
    ) = EngineTick(
        at = at,
        elapsedMs = movingMs,
        movingMs = movingMs,
        distanceMeters = 0.0,
        paused = false,
        stoppedForMs = 0,
        stoppedSince = null,
        currentContinuousMs = movingMs,
        signalLost = false,
        appGapMs = 0,
        sample = null,
    )
}
