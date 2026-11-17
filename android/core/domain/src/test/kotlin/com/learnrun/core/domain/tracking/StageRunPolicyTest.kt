package com.learnrun.core.domain.tracking

import com.learnrun.core.fixtures.tracking.TrackingStarts
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

// T222: 스테이지 러닝은 목표를 채우면 확인 없이 GOAL로 끝낸다(006 FR-025, 2026-11-11).
class StageRunPolicyTest {
    private val start = TrackingStarts.maintenance25Min().startSnapshot!!
    private val state = StageRunPolicy.initialState(NoPolicyInput, start)

    private fun tick(goalCompleted: Boolean) =
        EngineTick(
            at = Instant.parse("2026-11-11T00:01:00Z"),
            elapsedMs = 60_000,
            movingMs = 60_000,
            distanceMeters = 200.0,
            paused = false,
            stoppedForMs = 0,
            stoppedSince = null,
            currentContinuousMs = 60_000,
            signalLost = false,
            appGapMs = 0,
            sample = null,
            goalCompleted = goalCompleted,
        )

    @Test
    fun `목표 달성 이벤트에 GOAL 종료를 돌려준다`() {
        assertEquals(FinishReason.GOAL, StageRunPolicy.onEvent(state, RunEvent.GoalCompleted).finish)
    }

    @Test
    fun `목표 전 이벤트와 tick에는 종료하지 않는다`() {
        assertNull(StageRunPolicy.onEvent(state, RunEvent.Started(TrackingStarts.RUN_ID)).finish)
        assertNull(StageRunPolicy.onEvent(state, RunEvent.Resumed).finish)
        assertNull(StageRunPolicy.onTick(state, tick(goalCompleted = false)).finish)
    }

    @Test
    fun `완료한 뒤의 tick에도 GOAL 종료를 돌려줘 복구한 세션을 끝낸다`() {
        assertEquals(FinishReason.GOAL, StageRunPolicy.onTick(state, tick(goalCompleted = true)).finish)
    }

    @Test
    fun `종료를 돌려줄 때도 페이스 안내 설정은 그대로다`() {
        val decision = StageRunPolicy.onEvent(state, RunEvent.GoalCompleted)
        assertEquals(PaceCue.entries.toSet(), decision.paceCues)
        assertEquals(start.targetPace, decision.targetPace)
    }

    // 2026-11-17: 설정으로 자동 종료를 끈 러닝은 목표를 채워도 끝내지 않는다(006 FR-025, S15P31E104-689).
    private val off = StageRunPolicy.initialState(StagePolicyInput(autoFinish = false), start)

    @Test
    fun `자동 종료를 끈 러닝은 목표 달성 이벤트와 완료 뒤 tick에 종료하지 않는다`() {
        assertNull(StageRunPolicy.onEvent(off, RunEvent.GoalCompleted).finish)
        assertNull(StageRunPolicy.onTick(off, tick(goalCompleted = true)).finish)
        assertFalse(StageRunPolicy.autoFinishesOnGoal(off))
        assertEquals(PaceCue.entries.toSet(), StageRunPolicy.onEvent(off, RunEvent.GoalCompleted).paceCues)
    }

    @Test
    fun `입력이 없거나 켜짐이면 자동 종료한다`() {
        assertTrue(StageRunPolicy.autoFinishesOnGoal(state))
        val on = StageRunPolicy.initialState(StagePolicyInput(autoFinish = true), start)
        assertEquals(FinishReason.GOAL, StageRunPolicy.onEvent(on, RunEvent.GoalCompleted).finish)
    }

    @Test
    fun `끈 설정은 정책 상태로 저장해 입력 없는 복구에서도 꺼짐으로 읽는다`() {
        val text = StageRunPolicy.encodeState(off)
        assertNotNull(text)

        val restored = StageRunPolicy.decodeState(text, NoPolicyInput, start)

        assertFalse(StageRunPolicy.autoFinishesOnGoal(restored))
        assertNull(StageRunPolicy.onTick(restored, tick(goalCompleted = true)).finish)
    }

    @Test
    fun `켜짐은 이전 버전처럼 저장하지 않고 저장값이 없거나 깨지면 켜짐으로 본다`() {
        assertNull(StageRunPolicy.encodeState(state))
        assertTrue(StageRunPolicy.autoFinishesOnGoal(StageRunPolicy.decodeState(null, NoPolicyInput, start)))
        assertTrue(StageRunPolicy.autoFinishesOnGoal(StageRunPolicy.decodeState("{broken", NoPolicyInput, start)))
    }
}
