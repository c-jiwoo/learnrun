package com.learnrun.core.domain.assessment

import com.learnrun.core.domain.assessment.model.AssessmentHudState
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.tracking.EngineTick
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.PolicyState
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.fixtures.tracking.TrackingStarts
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 003 종료·음성 규칙이 006 정책 경계에서도 유지되는지 확인한다. */
class AssessmentRunPolicyTest {
    private val request = TrackingStarts.firstAssessment()
    private val snapshot = requireNotNull(request.startSnapshot)

    // 목표 도달은 이동 10분 뒤에만 종료라(FR-002) 시간은 이동 10분(M) 기준으로 적는다.
    private val m = AssessmentRules.MIN_MOVING_MS
    private val goal = requireNotNull(request.goalSnapshot).copy(goal = Goal(Axis.DURATION, durationMs = m + 10_000))

    private fun input(walkRun: Boolean = false) =
        AssessmentRunPolicy.Input(
            AssessmentPlanFactory.fromStart(
                goal.copy(assessmentConfiguration = if (walkRun) AssessmentConfiguration.WALK_RUN else AssessmentConfiguration.COMFORTABLE),
                snapshot,
            ),
        )

    private fun initial() = AssessmentRunPolicy.initialState(input(), snapshot)

    private fun tick(
        elapsed: Long,
        stopped: Long = 0,
        moving: Long = elapsed - stopped,
    ) = EngineTick(
        at =
            TrackingStarts
                .maintenance25Min()
                .startSnapshot!!
                .localDate
                .atStartOfDay(snapshot.zoneId)
                .toInstant()
                .plusMillis(elapsed),
        elapsedMs = elapsed,
        movingMs = elapsed,
        distanceMeters = 0.0,
        paused = false,
        stoppedForMs = stopped,
        stoppedSince = if (stopped > 0) request.startedAt?.plusMillis(elapsed - stopped) else null,
        currentContinuousMs = elapsed,
        signalLost = false,
        appGapMs = 0,
        sample = null,
        assessmentMovingMs = moving,
    )

    @Test fun `목표에 닿으면 종료하고 페이스 안내를 켜지 않는다`() {
        val decision = AssessmentRunPolicy.onTick(initial(), tick(m + 10_000))
        assertEquals(FinishReason.GOAL, decision.finish)
        assertTrue(decision.paceCues.isEmpty())
        assertNull(decision.targetPace)
    }

    @Test fun `멈춤 시간은 목표 이동 시간에서 제외한다`() {
        val stopped = AssessmentRunPolicy.onTick(initial(), tick(m + 10_000, 5_000))
        assertNull(stopped.finish)
        val resumed = AssessmentRunPolicy.onTick(stopped.state, tick(m + 12_000, moving = m + 5_000))
        assertNull(resumed.finish)
        assertEquals(FinishReason.GOAL, AssessmentRunPolicy.onTick(resumed.state, tick(m + 17_000, moving = m + 10_000)).finish)
    }

    @Test fun `멈춤 20초는 목표보다 먼저 종료한다`() {
        val at19 = AssessmentRunPolicy.onTick(initial(), tick(24_000, 19_000))
        assertNull(at19.finish)
        assertEquals(FinishReason.STOP, AssessmentRunPolicy.onTick(at19.state, tick(25_000, 20_000)).finish)
    }

    // 2026-11-13: 직접 일시정지도 멈춤과 같이 20초에 끝낸다. 결과 계산(MeasurementCalculator)이 일시정지 시작에서 자르는 것과 맞춘다.
    private fun paused(
        elapsed: Long,
        pausedFor: Long,
        stopped: Long = 0,
    ) = tick(elapsed, stopped).copy(paused = true, pausedSince = tick(elapsed - pausedFor).at)

    @Test fun `일시정지 20초는 일시정지를 누른 시각에 멈춤으로 끝낸다`() {
        val at19 = AssessmentRunPolicy.onTick(initial(), paused(5 * 60_000 + 19_000, 19_000))
        assertNull(at19.finish)
        val at20 = AssessmentRunPolicy.onTick(at19.state, paused(5 * 60_000 + 20_000, 20_000))
        assertEquals(FinishReason.STOP, at20.finish)
        assertEquals(listOf(AssessmentPhrases.STOPPED), at20.voice.map { it.phraseKey })
    }

    @Test fun `멈춘 뒤 이어 일시정지하면 멈춤이 시작된 시각부터 센다`() {
        // 6초 멈춘 뒤 일시정지를 눌러 14초가 지났다. 멈춤 시작부터 20초다.
        val decision = AssessmentRunPolicy.onTick(initial(), paused(5 * 60_000 + 20_000, 14_000, stopped = 20_000))
        assertEquals(FinishReason.STOP, decision.finish)
        assertNull(AssessmentRunPolicy.onTick(initial(), paused(5 * 60_000 + 19_000, 13_000, stopped = 19_000)).finish)
    }

    @Test fun `일시정지를 누르면 한 번 알리고 측정이 끝나기까지 남은 시간을 보인다`() {
        val pausedEvent = AssessmentRunPolicy.onEvent(initial(), RunEvent.Paused(PauseKind.MANUAL))
        assertEquals(listOf(AssessmentPhrases.PAUSED), pausedEvent.voice.map { it.phraseKey })
        val hud = AssessmentRunPolicy.onTick(pausedEvent.state, paused(5 * 60_000 + 7_600, 7_600)).view as AssessmentHudState
        assertEquals(12_400L, hud.stopEndRemainingMs)
        val running = AssessmentRunPolicy.onTick(initial(), tick(5 * 60_000)).view as AssessmentHudState
        assertNull(running.stopEndRemainingMs)
    }

    @Test fun `20초 안에 다시 시작하면 측정을 이어 간다`() {
        val pausedTick = AssessmentRunPolicy.onTick(initial(), paused(5 * 60_000 + 10_000, 10_000))
        assertNull(pausedTick.finish)
        val resumed = AssessmentRunPolicy.onTick(pausedTick.state, tick(5 * 60_000 + 40_000, moving = 5 * 60_000 + 30_000))
        assertNull(resumed.finish)
    }

    @Test fun `안전 상한에 닿으면 목표가 없어도 종료한다`() {
        val config = AssessmentRunPolicy.Input(AssessmentPlanFactory.fromStart(goal.copy(goal = null), snapshot))
        val state = AssessmentRunPolicy.initialState(config, snapshot)
        assertEquals(FinishReason.SAFETY_LIMIT, AssessmentRunPolicy.onTick(state, tick(config.plan.safetyLimitMs)).finish)
    }

    // 2026-11-09 전 WALK_RUN run도 구간 없이 다시 읽어 구간 전환 안내를 내지 않는다(T141).
    @Test fun `복구하면 시작 안내를 반복하지 않고 이전 걷고 달리기 run에도 구간 안내가 없다`() {
        val config = input(walkRun = true)
        val started = AssessmentRunPolicy.onEvent(AssessmentRunPolicy.initialState(config, snapshot), RunEvent.Started(snapshot.runId))
        assertEquals(listOf(AssessmentPhrases.START), started.voice.map { it.phraseKey })
        val walk = AssessmentRunPolicy.onTick(started.state, tick(60_000, moving = 0))
        assertTrue(walk.voice.isEmpty())
        val restored = AssessmentRunPolicy.decodeState(AssessmentRunPolicy.encodeState(walk.state), config, snapshot)
        assertTrue(AssessmentRunPolicy.onEvent(restored, RunEvent.Started(snapshot.runId)).voice.isEmpty())
        assertTrue(AssessmentRunPolicy.onTick(restored, tick(60_000, moving = 0)).voice.isEmpty())
    }

    @Test fun `종료 기록은 측정 completed를 비운다`() {
        assertNull(AssessmentRunPolicy.finalize(initial(), Tracking.empty().copy(completed = true), FinishReason.USER).tracking.completed)
    }

    @Test fun `읽을 수 없는 복구 상태로 측정을 새로 시작하지 않는다`() {
        val broken = AssessmentRunPolicy.decodeState("broken", input(), snapshot)
        assertEquals(FinishReason.APP_EXIT, AssessmentRunPolicy.onEvent(broken, RunEvent.Started(snapshot.runId)).finish)
    }

    @Test fun `복구 후에도 저장된 제외 구간을 반영한 이동 시간을 쓴다`() {
        val stopped = AssessmentRunPolicy.onTick(initial(), tick(m + 10_000, 5_000))
        val restored = AssessmentRunPolicy.decodeState(AssessmentRunPolicy.encodeState(stopped.state), input(), snapshot)
        val resumed = AssessmentRunPolicy.onTick(restored, tick(m + 12_000, moving = m + 5_000))
        assertNull(resumed.finish)
        assertEquals(FinishReason.GOAL, AssessmentRunPolicy.onTick(resumed.state, tick(m + 17_000, moving = m + 10_000)).finish)
    }

    @Test fun `앱 공백과 수동 일시정지 시간을 멈춤에서 두 번 빼지 않는다`() {
        val stopped = AssessmentRunPolicy.onTick(initial(), tick(m + 10_000, 5_000))
        val gap =
            AssessmentRunPolicy.onTick(
                stopped.state,
                tick(m + 15_000, 10_000).copy(movingMs = m + 10_000, paused = true, appGapMs = 5_000),
            )
        val resumed = AssessmentRunPolicy.onTick(gap.state, tick(m + 17_000, moving = m + 5_000).copy(movingMs = m + 12_000))
        assertNull(resumed.finish)
        assertEquals(
            FinishReason.GOAL,
            AssessmentRunPolicy.onTick(resumed.state, tick(m + 22_000, moving = m + 10_000).copy(movingMs = m + 17_000)).finish,
        )
    }

    @Test fun `거리 목표도 기존 측정 종료 규칙으로 판단한다`() {
        val config =
            AssessmentRunPolicy.Input(
                AssessmentPlanFactory.fromStart(
                    goal.copy(goal = Goal(Axis.DISTANCE, distanceMeters = 100.0)),
                    snapshot.copy(axis = Axis.DISTANCE),
                ),
            )
        val state = AssessmentRunPolicy.initialState(config, snapshot)
        assertNull(AssessmentRunPolicy.onTick(state, tick(m + 1_000).copy(distanceMeters = 99.0)).finish)
        assertEquals(FinishReason.GOAL, AssessmentRunPolicy.onTick(state, tick(m + 1_000).copy(distanceMeters = 100.0)).finish)
    }

    @Test fun `목표에 이동 10분 전에 닿으면 이동 10분까지 잰다`() {
        val config =
            AssessmentRunPolicy.Input(
                AssessmentPlanFactory.fromStart(
                    goal.copy(goal = Goal(Axis.DISTANCE, distanceMeters = 100.0)),
                    snapshot.copy(axis = Axis.DISTANCE),
                ),
            )
        val state = AssessmentRunPolicy.initialState(config, snapshot)
        assertNull(AssessmentRunPolicy.onTick(state, tick(m - 1_000).copy(distanceMeters = 100.0)).finish)
        assertEquals(FinishReason.GOAL, AssessmentRunPolicy.onTick(state, tick(m).copy(distanceMeters = 100.0)).finish)
    }

    @Test fun `tick 사이의 이벤트에서도 마지막 HUD 값을 지우지 않는다`() {
        val first = AssessmentRunPolicy.onTick(initial(), tick(1_000))
        assertEquals(first.view, AssessmentRunPolicy.onEvent(first.state, RunEvent.Resumed).view)
    }
}
