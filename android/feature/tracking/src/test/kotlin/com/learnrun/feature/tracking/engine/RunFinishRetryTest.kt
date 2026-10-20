package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.LocationPermission
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.domain.tracking.StageRunPolicy
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.fixtures.fake.FakePermissionStateProvider
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.tracking.ReplayClock
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

// T030: 종료 저장이 실패하면 FINISHING으로 남아 다시 확정한다(FR-004). outbox 1건 확인은 core:data RunCheckpointWriterTest에 있다.
@OptIn(ExperimentalCoroutinesApi::class)
class RunFinishRetryTest {
    private val track = TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS)

    @Test
    fun `저장이 실패하면 세션 행이 FINISHING으로 남고 다시 시도해 확정한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.store.failFinish = 1
            h.engine.begin()
            h.replay(track, toSecond = 30)

            val first = h.engine.finish(FinishReason.USER)

            assertTrue((first as DomainResult.Failure).error is DomainError.Unavailable)
            assertEquals(RunSessionState.FINISHING, h.store.row!!.state)
            assertEquals(FinishReason.USER, h.store.row!!.finishReason)
            assertFalse(h.engine.finished)

            assertEquals(DomainResult.Success(Unit), h.engine.retryFinish())
            assertTrue(h.engine.finished)
            assertEquals(
                TrackingEndReason.USER,
                h.store.finished
                    .single()
                    .trackingEndReason,
            )
        }

    @Test
    fun `앱을 다시 열면 묻지 않고 남은 FINISHING 행을 확정한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val clock = ReplayClock()
            val runs = InMemoryRunRepository(Id(UUID.fromString("11111111-1111-4111-8111-000000000006")), clock, SeededIdGenerator(6))
            val store = FakeRunSessionStore(runs).apply { failFinish = 1 }
            runs.start(TrackingStarts.maintenance25Min())
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope, clock = clock, store = store)
            h.engine.begin()
            h.replay(track, toSecond = 30)
            h.engine.finish(FinishReason.USER)
            // 다시 시도하기 전에 프로세스가 죽었다.
            clock.advanceMs(60_000)
            val permissions =
                FakePermissionStateProvider(
                    clock,
                    FakePermissionStateProvider.deniedState(clock).copy(location = LocationPermission.WHILE_IN_USE),
                )
            val recovery = RunRecovery(store, runs, permissions, mapOf("STAGE" to StageRunPolicy), clock, clock, TrackingRuleConfig.DEFAULT)

            val plan = recovery.assess() as RunRecovery.Plan.Close
            assertEquals(FinishReason.USER, plan.reason)
            assertEquals(DomainResult.Success(Unit), recovery.close(plan.session, plan.reason))

            val record = runs.observe(TrackingStarts.RUN_ID).first()!!
            assertEquals(TrackingEndReason.USER, record.tracking.trackingEndReason)
            assertNull(store.active())
            // 한 번 확정한 run은 다시 확정하지 않고 행만 지운다.
            assertEquals(1, runs.records().count { !it.inProgress })
        }
}
