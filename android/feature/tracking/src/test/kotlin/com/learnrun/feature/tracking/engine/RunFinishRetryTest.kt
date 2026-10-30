package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.LocationPermission
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.RunEvent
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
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
            assertTrue(
                h.holder.snapshot.value!!
                    .finishSaveError is DomainError.Unavailable,
            )
            assertNull(h.holder.finishedRun.value)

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
            // 10초 checkpoint 이후 7초의 진행분도 종료 확정 전에 저장해야 한다.
            h.replay(track, toSecond = 37)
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
            assertEquals(37_000L, record.tracking.elapsedMs)
            assertEquals(TrackReplaySource.DEFAULT_START.plusSeconds(37), record.tracking.endedAt)
            assertTrue(record.tracking.routePoints.any { it.at > TrackReplaySource.DEFAULT_START.plusSeconds(30) })
            assertNull(store.active())
            // 한 번 확정한 run은 다시 확정하지 않고 행만 지운다.
            assertEquals(1, runs.records().count { !it.inProgress })
        }

    @Test
    fun `종료 직전 중간 저장까지 실패하면 재시도 때 그 진행분부터 다시 쓴다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()
            h.replay(track, toSecond = 37)
            h.store.checkpointError = IllegalStateException("database is locked")
            h.store.failFinish = 2

            assertTrue(h.engine.finish(FinishReason.USER) is DomainResult.Failure)
            // 저장소 장애 동안에는 마지막으로 성공한 30초 저장 지점만 남는다.
            assertEquals(30_000L, h.store.row!!.elapsedMs)

            h.store.checkpointError = null
            assertTrue(h.engine.retryFinish() is DomainResult.Failure)
            // 확정은 또 실패했지만 종료 시점 진행분은 복구 행에 남아, 여기서 프로세스가 죽어도 37초까지 복구한다.
            assertEquals(37_000L, h.store.row!!.elapsedMs)
            assertEquals(RunSessionState.FINISHING, h.store.row!!.state)

            assertEquals(DomainResult.Success(Unit), h.engine.retryFinish())
            assertEquals(
                37_000L,
                h.store.finished
                    .single()
                    .elapsedMs,
            )
        }

    @Test
    fun `종료가 음성 대기 중일 때 retryFinish가 끼어들어도 사유를 바꾸지 않고 한 번만 확정한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope, awaitVoiceStarted = { gate.await() })
            h.engine.begin()
            h.replay(track, toSecond = 30)

            val first = async { h.engine.finish(FinishReason.LOCATION_OFF) }
            val retry = async { h.engine.retryFinish() }
            gate.complete(Unit)

            assertEquals(DomainResult.Success(Unit), first.await())
            assertEquals(DomainResult.Success(Unit), retry.await())
            assertEquals(
                TrackingEndReason.LOCATION_OFF,
                h.store.finished
                    .single()
                    .trackingEndReason,
            )
            assertEquals(1, h.events.count { it is RunEvent.Finished })
        }

    @Test
    fun `확정한 뒤 늦게 온 retryFinish는 다시 저장하거나 Finished를 또 내지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()
            h.replay(track, toSecond = 30)
            h.engine.finish(FinishReason.USER)

            assertEquals(DomainResult.Success(Unit), h.engine.retryFinish())
            assertEquals(1, h.store.finished.size)
            assertEquals(1, h.events.count { it is RunEvent.Finished })
        }

    @Test
    fun `중간 저장에서 예외가 나도 기록을 이어 가고 다음 tick에 다시 저장한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()
            h.store.checkpointError = IllegalStateException("database is locked")
            h.replay(track, toSecond = 12)
            val saved = h.store.checkpoints.size

            h.store.checkpointError = null
            h.replay(track, fromSecond = 13, toSecond = 13)

            assertEquals(saved + 1, h.store.checkpoints.size)
            assertEquals(13_000L, h.store.row!!.elapsedMs)
        }

    @Test
    fun `종료 저장에서 예외가 나면 실패로 돌려주고 FINISHING으로 남아 다시 시도한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()
            h.replay(track, toSecond = 30)
            h.store.finishError = IllegalStateException("disk full")

            val first = h.engine.finish(FinishReason.USER)

            assertTrue(first is DomainResult.Failure)
            assertFalse(h.engine.finished)
            assertEquals(RunSessionState.FINISHING, h.engine.currentState)
            h.store.finishError = null
            assertEquals(DomainResult.Success(Unit), h.engine.retryFinish())
            assertEquals(
                TrackingEndReason.USER,
                h.store.finished
                    .single()
                    .trackingEndReason,
            )
        }
}
