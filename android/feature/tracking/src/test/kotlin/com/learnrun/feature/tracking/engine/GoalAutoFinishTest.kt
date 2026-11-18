package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.port.StartRequest
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.domain.tracking.StagePolicyInput
import com.learnrun.core.domain.tracking.TrackingPhrases
import com.learnrun.core.domain.tracking.TrackingRuleConfig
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
import java.time.Duration

// T222: 스테이지 러닝은 목표를 채우면 안내 뒤 확인 없이 GOAL로 끝낸다(006 FR-025, 2026-11-11).
@OptIn(ExperimentalCoroutinesApi::class)
class GoalAutoFinishTest {
    private val track = TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS)

    private fun oneMinute(kind: RunKind): StartRequest =
        TrackingStarts.stage(
            Goal(Axis.DURATION, durationMs = 60_000),
            kind,
            TrackReplaySource.DEFAULT_START,
            TrackingStarts.RUN_ID,
            TrackingStarts.TARGET_PACE,
            RunMode.PHONE,
            emptyList(),
        )

    @Test
    fun `기록 유지는 목표를 채우면 달성 안내 뒤 GOAL로 자동 종료한다`() = autoFinishes(RunKind.MAINTENANCE)

    @Test
    fun `기록 도전은 목표를 채우면 달성 안내 뒤 GOAL로 자동 종료한다`() = autoFinishes(RunKind.CHALLENGE)

    private fun autoFinishes(kind: RunKind) =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(oneMinute(kind), backgroundScope)
            h.engine.begin()

            h.replay(track, toSecond = 120)

            assertTrue(h.engine.finished)
            val tracking = h.store.finished.single()
            assertEquals(TrackingEndReason.GOAL, tracking.trackingEndReason)
            assertEquals(true, tracking.completed)
            val goalAt = tracking.goalCompletedAt!!
            // 목표를 채운 다음 tick 안에 끝낸다. 목표 뒤로 기록을 더 쌓지 않는다.
            assertTrue(Duration.between(goalAt, tracking.endedAt) <= Duration.ofSeconds(1), "목표 $goalAt, 종료 ${tracking.endedAt}")
            assertEquals(1, h.voice.requests.count { it.phraseKey == TrackingPhrases.GOAL_COMPLETED })
            val goalEvent = h.events.indexOf(RunEvent.GoalCompleted)
            val finishing = h.events.indexOf(RunEvent.Finishing(FinishReason.GOAL))
            assertTrue(goalEvent in 0 until finishing, "달성 알림 뒤에 종료를 시작해야 한다: ${h.events}")
            assertEquals(1, h.events.count { it is RunEvent.Finishing })
        }

    @Test
    fun `자동 종료를 끈 러닝은 목표 뒤에도 기록을 이어 가고 사용자가 끝내면 USER로 저장한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(oneMinute(RunKind.CHALLENGE), backgroundScope, policyInput = StagePolicyInput(autoFinish = false))
            h.engine.begin()

            h.replay(track, toSecond = 120)

            assertFalse(h.engine.finished)
            assertEquals(RunSessionState.RUNNING, h.engine.currentState)
            assertTrue(
                h.holder.snapshot.value!!
                    .goalCompleted,
            )
            assertEquals(0, h.voice.requests.count { it.phraseKey == TrackingPhrases.GOAL_COMPLETED })
            assertEquals(1, h.voice.requests.count { it.phraseKey == TrackingPhrases.GOAL_COMPLETED_CONTINUE })
            assertTrue(h.events.none { it is RunEvent.Finishing })

            assertEquals(DomainResult.Success(Unit), h.engine.finish(FinishReason.USER))

            val tracking = h.store.finished.single()
            assertEquals(TrackingEndReason.USER, tracking.trackingEndReason)
            assertEquals(true, tracking.completed)
            val goalAt = tracking.goalCompletedAt!!
            // 목표 뒤 1분 가까이 더 기록했다. 판정은 009가 goalCompletedAt에서 자른다.
            assertTrue(Duration.between(goalAt, tracking.endedAt) >= Duration.ofSeconds(50), "목표 $goalAt, 종료 ${tracking.endedAt}")
        }

    @Test
    fun `목표를 채운 채 복구한 세션은 첫 tick에 GOAL로 끝낸다`() =
        runTest(UnconfinedTestDispatcher()) {
            val req = oneMinute(RunKind.MAINTENANCE)
            val config = TrackingRuleConfig.DEFAULT.copy(checkpointIntervalMs = 1_000)
            // 자동 종료가 저장되기 전에 끊긴 상황을 만들려고, 달리는 동안은 자동 종료를 끈 정책으로 목표 뒤까지 중간 저장한다.
            val h = EngineHarness(req, backgroundScope, policy = KeepRecordingStagePolicy, config = config)
            h.engine.begin()
            h.replay(track, toSecond = 65)
            val session = h.store.row!!
            assertNotNull(session.goalCompletedAt)

            val restored = EngineHarness(req, backgroundScope, session = session, clock = h.clock, config = config)
            restored.engine.resumeAfterGap(1_000)
            restored.engine.tick()

            assertTrue(restored.engine.finished)
            val tracking = restored.store.finished.single()
            assertEquals(TrackingEndReason.GOAL, tracking.trackingEndReason)
            assertEquals(session.goalCompletedAt, tracking.goalCompletedAt)
        }

    @Test
    fun `자동 종료를 끈 채 목표 뒤에 복구한 세션은 이어 달려도 끝내지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val req = oneMinute(RunKind.MAINTENANCE)
            val config = TrackingRuleConfig.DEFAULT.copy(checkpointIntervalMs = 1_000)
            val h = EngineHarness(req, backgroundScope, config = config, policyInput = StagePolicyInput(autoFinish = false))
            h.engine.begin()
            h.replay(track, toSecond = 65)
            val session = h.store.row!!
            assertNotNull(session.goalCompletedAt)

            // 복구는 정책 입력 없이 저장된 정책 상태만으로 엔진을 다시 만든다.
            val restored = EngineHarness(req, backgroundScope, session = session, clock = h.clock, config = config)
            restored.engine.resumeAfterGap(1_000)
            restored.engine.tick()

            assertFalse(restored.engine.finished)
            assertEquals(RunSessionState.RUNNING, restored.engine.currentState)
        }

    @Test
    fun `사용자 종료 중에 목표가 확정되면 완료 시각만 남기고 안내 없이 USER로 끝낸다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(oneMinute(RunKind.MAINTENANCE), backgroundScope)
            h.engine.begin()
            h.replay(track, toSecond = 59)
            assertFalse(
                h.holder.snapshot.value!!
                    .goalCompleted,
            )

            // 다음 tick 전에 길게 눌러 끝냈다. 종료 직전 advance에서 60초 목표가 처음 확정된다.
            h.clock.advanceTo(60 * EngineHarness.SECOND + EngineHarness.SECOND / 2)
            h.engine.finish(FinishReason.USER)

            val tracking = h.store.finished.single()
            assertEquals(TrackingEndReason.USER, tracking.trackingEndReason)
            assertEquals(true, tracking.completed)
            assertNotNull(tracking.goalCompletedAt)
            assertEquals(0, h.voice.requests.count { it.phraseKey == TrackingPhrases.GOAL_COMPLETED })
            assertEquals(listOf(RunEvent.Finishing(FinishReason.USER)), h.events.filterIsInstance<RunEvent.Finishing>())
        }

    @Test
    fun `자동 종료 저장이 실패하면 FINISHING으로 남고 재시도도 GOAL로 저장한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(oneMinute(RunKind.MAINTENANCE), backgroundScope)
            h.store.failFinish = 1
            h.engine.begin()

            h.replay(track, toSecond = 70)

            assertFalse(h.engine.finished)
            assertEquals(RunSessionState.FINISHING, h.engine.currentState)
            assertEquals(FinishReason.GOAL, h.store.row!!.finishReason)
            // 저장 실패 뒤 다른 종료 요청이 와도 처음 종료 사유를 지킨다.
            assertEquals(DomainResult.Success(Unit), h.engine.finish(FinishReason.USER))
            assertTrue(h.engine.finished)
            assertEquals(
                TrackingEndReason.GOAL,
                h.store.finished
                    .single()
                    .trackingEndReason,
            )
        }
}
