package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.LocationPermission
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.port.StartRequest
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.PolicyResult
import com.learnrun.core.domain.tracking.PolicyState
import com.learnrun.core.domain.tracking.RunPolicy
import com.learnrun.core.domain.tracking.StageRunPolicy
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.fixtures.fake.FakePermissionStateProvider
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.tracking.ReplayClock
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

// T086: 006 종료 저장이 009 ShortRunPolicy로 짧은 기록의 전송 보류(hold)를 정해 001 RunRepository.finish에 같이 넘긴다(FR-006, research 15절).
// 종료 tracking과 hold 행이 한 Room 트랜잭션이라 사이에 sync가 끼어들 수 없다는 것은 core:data UploadHoldRepositoryTest가 본다.
// 여기서는 엔진·복구가 tracking과 hold 여부를 한 번의 finish 호출로 넘기는지 본다.
@OptIn(ExperimentalCoroutinesApi::class)
class ShortRunHoldTest {
    private val track = TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS)

    /** 001 저장소까지 연결한 엔진. 30초면 500m·3분 미만인 짧은 기록이다. */
    private class Wired(
        request: StartRequest,
        scope: CoroutineScope,
        policy: RunPolicy = StageRunPolicy,
    ) {
        val clock = ReplayClock()
        val runs = InMemoryRunRepository(Id(UUID.fromString("11111111-1111-4111-8111-000000000086")), clock, SeededIdGenerator(86))
        val store = FakeRunSessionStore(runs)
        val policies: Map<String, RunPolicy> = mapOf("STAGE" to policy, "ASSESSMENT" to RecordingPolicy())
        val harness = EngineHarness(request, scope, policy = policy, clock = clock, store = store)

        suspend fun start(request: StartRequest) {
            runs.start(request)
            harness.engine.begin()
        }

        suspend fun tracking(): Tracking = runs.observe(TrackingStarts.RUN_ID).first()!!.tracking

        fun held(): Boolean = TrackingStarts.RUN_ID in runs.heldRunIds()

        fun recovery() =
            RunRecovery(
                store,
                runs,
                FakePermissionStateProvider(
                    clock,
                    FakePermissionStateProvider.deniedState(clock).copy(location = LocationPermission.WHILE_IN_USE),
                ),
                policies,
                clock,
                clock,
                TrackingRuleConfig.DEFAULT,
            )
    }

    private suspend fun wired(
        scope: CoroutineScope,
        request: StartRequest = TrackingStarts.maintenance25Min(),
        policy: RunPolicy = StageRunPolicy,
    ): Wired = Wired(request, scope, policy).also { it.start(request) }

    @Test
    fun `짧은 기록을 끝내면 종료 tracking과 hold를 한 번의 finish로 쓴다`() =
        runTest(UnconfinedTestDispatcher()) {
            val w = wired(backgroundScope)
            w.harness.replay(track, toSecond = 30)

            assertEquals(DomainResult.Success(Unit), w.harness.engine.finish(FinishReason.USER))

            val tracking = w.tracking()
            assertTrue(tracking.distanceMeters < 500.0 && tracking.movingMs < 180_000)
            assertEquals(listOf(true), w.store.holdUploads)
            assertTrue(w.held())
            // 결과 화면 이동(006 종료 흐름)은 그대로다.
            assertEquals(TrackingStarts.RUN_ID, w.harness.holder.finishedRun.value)
        }

    @Test
    fun `저장 실패 뒤 retryFinish로 확정해도 hold를 같이 쓴다`() =
        runTest(UnconfinedTestDispatcher()) {
            val w = wired(backgroundScope)
            w.store.failFinish = 1
            w.harness.replay(track, toSecond = 30)

            assertTrue(w.harness.engine.finish(FinishReason.USER) is DomainResult.Failure)
            assertFalse(w.held())
            assertEquals(DomainResult.Success(Unit), w.harness.engine.retryFinish())

            assertEquals(listOf(true, true), w.store.holdUploads)
            assertTrue(w.held())
        }

    @Test
    fun `저장 실패 뒤 다음 실행의 RunRecovery가 확정해도 hold를 같이 쓴다`() =
        runTest(UnconfinedTestDispatcher()) {
            val w = wired(backgroundScope)
            w.store.failFinish = 1
            w.harness.replay(track, toSecond = 30)
            w.harness.engine.finish(FinishReason.USER)
            w.clock.advanceMs(60_000)

            val plan = w.recovery().assess() as RunRecovery.Plan.Close
            assertEquals(DomainResult.Success(Unit), w.recovery().close(plan.session, plan.reason))

            assertFalse(w.tracking().inProgress)
            assertEquals(true, w.store.holdUploads.last())
            assertTrue(w.held())
        }

    @Test
    fun `프로세스가 죽은 짧은 기록을 RunRecovery가 마지막 저장 지점에서 끝내도 hold를 같이 쓴다`() =
        runTest(UnconfinedTestDispatcher()) {
            val w = wired(backgroundScope)
            w.harness.replay(track, toSecond = 30)
            // 하루가 지나 묻지 않고 끝낸다(APP_EXIT).
            w.clock.advanceMs(25 * 60 * 60_000L)

            val plan = w.recovery().assess() as RunRecovery.Plan.Close
            assertEquals(FinishReason.APP_EXIT, plan.reason)
            assertEquals(DomainResult.Success(Unit), w.recovery().close(plan.session, plan.reason))

            assertEquals(listOf(true), w.store.holdUploads)
            assertTrue(w.held())
        }

    @Test
    fun `004 목표를 채운 짧은 기록은 hold하지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val w = wired(backgroundScope, policy = GoalCompletedPolicy)
            w.harness.replay(track, toSecond = 30)

            w.harness.engine.finish(FinishReason.GOAL)

            assertEquals(true, w.tracking().completed)
            assertEquals(listOf(false), w.store.holdUploads)
            assertFalse(w.held())
        }

    @Test
    fun `측정은 짧아도 hold하지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val request = TrackingStarts.firstAssessment()
            val w = wired(backgroundScope, request = request, policy = RecordingPolicy())
            w.harness.replay(track, toSecond = 30)

            w.harness.engine.finish(FinishReason.USER)

            assertEquals(listOf(false), w.store.holdUploads)
            assertFalse(w.held())
        }

    @Test
    fun `시작 실패로 끝난 기록은 hold하지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val w = wired(backgroundScope)

            w.harness.engine.finish(FinishReason.START_FAILED)

            assertEquals(listOf(false), w.store.holdUploads)
            assertFalse(w.held())
        }

    @Test
    fun `500m·3분을 넘긴 일반 길이 기록은 hold하지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val w = wired(backgroundScope)
            w.harness.replay(track)

            w.harness.engine.finish(FinishReason.USER)

            val tracking = w.tracking()
            assertTrue(tracking.distanceMeters >= 500.0 && tracking.movingMs >= 180_000)
            assertEquals(listOf(false), w.store.holdUploads)
            assertFalse(w.held())
        }

    /** 004가 배치한 목표를 채운 것처럼 completed를 true로 확정하는 정책. 나머지는 [StageRunPolicy]와 같다. */
    private object GoalCompletedPolicy : RunPolicy by StageRunPolicy {
        override fun finalize(
            state: PolicyState,
            tracking: Tracking,
            reason: FinishReason,
        ): PolicyResult = PolicyResult(StageRunPolicy.finalize(state, tracking, reason).tracking.copy(completed = true))
    }
}
