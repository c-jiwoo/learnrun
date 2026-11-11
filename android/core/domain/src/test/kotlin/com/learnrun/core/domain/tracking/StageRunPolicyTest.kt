package com.learnrun.core.domain.tracking

import com.learnrun.core.fixtures.tracking.TrackingStarts
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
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
}
