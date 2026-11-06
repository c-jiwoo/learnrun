package com.learnrun.core.fixtures.tracking

import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.tracking.AltitudeSource
import com.learnrun.core.domain.tracking.EmptyPolicyState
import com.learnrun.core.domain.tracking.EngineTick
import com.learnrun.core.domain.tracking.ExcludedReason
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.LiveGap
import com.learnrun.core.domain.tracking.MetronomeOutcome
import com.learnrun.core.domain.tracking.MetronomeSource
import com.learnrun.core.domain.tracking.PolicyDecision
import com.learnrun.core.domain.tracking.PolicyInput
import com.learnrun.core.domain.tracking.PolicyResult
import com.learnrun.core.domain.tracking.PolicyState
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.domain.tracking.RunPolicy
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T010: 003·007·008이 쓰는 fake 엔진이 실제 엔진과 같은 순서로 정책을 부른다.
class FakeRunEngineTest {
    private val start = TrackingStarts.maintenance25Min().startSnapshot!!

    /** 이동 시간 1,500ms에 깨워 달라고 하고 tick마다 이동 시간을 남기는 정책. */
    private class RecordingPolicy : RunPolicy {
        val tickMoving = mutableListOf<Long>()

        override fun initialState(
            input: PolicyInput,
            start: RunStartSnapshot,
        ): PolicyState = EmptyPolicyState

        override fun onTick(
            state: PolicyState,
            tick: EngineTick,
        ): PolicyDecision {
            tickMoving += tick.movingMs
            return PolicyDecision(null, emptySet(), wakeAtMovingMs = 1_500, state = state, policyTag = "FAST:0")
        }

        override fun onEvent(
            state: PolicyState,
            event: RunEvent,
        ) = PolicyDecision(null, emptySet(), state = state)

        override fun onExternalSignal(
            state: PolicyState,
            signal: FatigueSignal,
        ) = PolicyDecision(null, emptySet(), state = state)

        override fun finalize(
            state: PolicyState,
            tracking: Tracking,
            reason: FinishReason,
        ) = PolicyResult(tracking.copy(completed = true))
    }

    @Test
    fun `예약한 이동 시간에 tick을 한 번 더 부른다`() {
        val policy = RecordingPolicy()
        val engine = FakeRunEngine(start, RunKind.MAINTENANCE, policy)
        engine.begin()

        engine.advanceSeconds(3)

        assertEquals(listOf(1_000L, 1_500L, 2_000L, 3_000L), policy.tickMoving)
        assertEquals("FAST:0", engine.emittedSamples.last().policyTag)
    }

    @Test
    fun `일시정지 중에는 이동 시간이 늘지 않고 샘플은 판정 제외로 나온다`() {
        val engine = FakeRunEngine(start, RunKind.MAINTENANCE)
        engine.begin()
        engine.advanceSeconds(10)
        engine.pause()
        engine.advanceSeconds(5)

        val last = engine.emittedSamples.last()
        assertEquals(15_000L, last.elapsedMs)
        assertEquals(10_000L, last.movingMs)
        assertEquals(ExcludedReason.PAUSED_MANUAL, last.excludedReason)
        assertTrue(engine.emittedEvents.any { it is RunEvent.Paused })
    }

    @Test
    fun `liveGap은 움직이는 초에만 샘플에 붙는다`() {
        val engine = FakeRunEngine(start, RunKind.MAINTENANCE)
        engine.liveGap = LiveGap(400.0, 0.05, AltitudeSource.BAROMETER)
        engine.begin()
        engine.advanceSeconds(1)
        engine.speedMps = 0.0
        engine.advanceSeconds(1)

        assertEquals(400.0, engine.emittedSamples[0].liveGap?.gapPaceSecPerKm)
        assertNull(engine.emittedSamples[1].liveGap)
        assertEquals(ExcludedReason.STOPPED_EXCLUDED, engine.emittedSamples[1].excludedReason)
    }

    @Test
    fun `사용자가 끈 메트로놈은 008 요청에 제안만 한다`() {
        val engine = FakeRunEngine(start, RunKind.MAINTENANCE)
        engine.begin()

        assertEquals(MetronomeOutcome.TurnedOn(170), engine.requestOn(MetronomeSource.FATIGUE, null))
        assertEquals(MetronomeOutcome.AlreadyOn, engine.requestOn(MetronomeSource.FATIGUE, null))
        engine.setMetronome(false)
        assertEquals(MetronomeOutcome.SuggestedOnly, engine.requestOn(MetronomeSource.FATIGUE, null))
    }

    @Test
    fun `종료하면 정책 finalize 결과를 돌려주고 snapshot이 사라진다`() {
        val engine = FakeRunEngine(start, RunKind.MAINTENANCE, RecordingPolicy())
        engine.begin()
        engine.advanceSeconds(2)

        val result = engine.finish()

        assertEquals(true, result.tracking.completed)
        assertNull(engine.snapshot.value)
        assertTrue(engine.emittedEvents.last() is RunEvent.Finished)
    }
}
