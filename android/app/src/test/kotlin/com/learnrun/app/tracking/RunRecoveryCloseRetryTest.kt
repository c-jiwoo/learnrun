package com.learnrun.app.tracking

import android.app.Application
import com.learnrun.app.watch.RunControllerHarness
import com.learnrun.core.data.tracking.RunCheckpointWriter
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.LocationPermission
import com.learnrun.core.domain.port.TrackingPatch
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.LocationAvailability
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.LocationUpdates
import com.learnrun.core.domain.tracking.RecoveryDecision
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.fixtures.fake.FakePermissionStateProvider
import com.learnrun.core.fixtures.fake.RecordingSyncCoordinator
import com.learnrun.core.fixtures.tracking.TrackingStarts
import com.learnrun.feature.tracking.engine.RunContext
import com.learnrun.feature.tracking.engine.RunSessions
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.UUID

/** 러너가 없는 냉시작에서도 실제 Room 종료 실패를 알리고 같은 체크포인트를 재시도한다(006 FR-004). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class RunRecoveryCloseRetryTest {
    private val harness =
        RunControllerHarness(
            RuntimeEnvironment.getApplication(),
            Id(UUID.fromString("00000000-0346-4000-8000-000000000001")),
            seed = 346,
        )

    @Before
    fun setUp() = runBlocking { harness.open() }

    @After
    fun tearDown() = runBlocking { harness.close() }

    @Test(timeout = 30_000)
    fun `냉시작 FINISHING 저장 실패 뒤 finish로 원래 이유와 진행분을 확정하고 결과는 한 번만 전달한다`() = verifyRetry(finishing = true)

    @Test(timeout = 30_000)
    fun `명시적 복구 FINISH 저장 실패도 계획을 유지하고 finish로 확정한다`() = verifyRetry(finishing = false)

    @Test(timeout = 30_000)
    fun `복구 확정 중 Room 예외가 나도 저장 중으로 멈추지 않고 재시도할 수 있는 실패로 남긴다`() =
        runBlocking {
            val startedAt = harness.clock.now().minusSeconds(90)
            val request = TrackingStarts.maintenance25Min(startedAt = startedAt).copy(startedAt = startedAt)
            assertTrue(harness.runs.start(request) is DomainResult.Success)
            val runId = requireNotNull(request.runId)
            val record = harness.runs.observe(runId).first()!!
            val session =
                RunSessions.fresh(RunContext.of(record), harness.clock, harness.monotonic, TrackingRuleConfig.DEFAULT).copy(
                    state = RunSessionState.FINISHING,
                    finishReason = FinishReason.USER,
                )
            val store = RunCheckpointWriter(harness.databases, harness.runs, RecordingSyncCoordinator())
            assertEquals(DomainResult.Success(Unit), store.checkpoint(session, null))
            val controller = harness.controller()
            val db = harness.databases.require()
            // run 조회가 SQLiteException을 던지게 한다. 복구 행(run_sessions)은 그대로 읽힌다.
            db.openHelper.writableDatabase.execSQL("ALTER TABLE runs RENAME TO runs_hidden")
            try {
                controller.checkRecovery()

                assertTrue(controller.closingRecovery.value?.error is DomainError.Unavailable)
                assertEquals(RunSessionState.FINISHING, store.active()!!.state)
            } finally {
                db.openHelper.writableDatabase.execSQL("ALTER TABLE runs_hidden RENAME TO runs")
            }
        }

    private fun verifyRetry(finishing: Boolean) =
        runBlocking {
            val startedAt = harness.clock.now().minusSeconds(90)
            val request = TrackingStarts.maintenance25Min(startedAt = startedAt).copy(startedAt = startedAt)
            assertTrue(harness.runs.start(request) is DomainResult.Success)
            val runId = requireNotNull(request.runId)
            val record = harness.runs.observe(runId).first()!!
            val reason = if (finishing) FinishReason.PERMISSION_REVOKED else FinishReason.APP_EXIT
            val session =
                RunSessions.fresh(RunContext.of(record), harness.clock, harness.monotonic, TrackingRuleConfig.DEFAULT).copy(
                    state = if (finishing) RunSessionState.FINISHING else RunSessionState.RUNNING,
                    finishReason = reason.takeIf { finishing },
                    elapsedMs = 90_000,
                    movingMs = 60_000,
                    distanceMeters = 120.0,
                    currentContinuousMs = 60_000,
                    maxContinuousMovingMs = 60_000,
                    nextSplitIndex = 1,
                )
            val store = RunCheckpointWriter(harness.databases, harness.runs, RecordingSyncCoordinator())
            assertEquals(
                DomainResult.Success(Unit),
                store.checkpoint(
                    session,
                    TrackingPatch(
                        elapsedMs = session.elapsedMs,
                        movingMs = session.movingMs,
                        maxContinuousMovingMs = session.maxContinuousMovingMs,
                        durationGoalAchieved = false,
                        distanceMeters = session.distanceMeters,
                        averagePaceSecPerKm = 500.0,
                        stepCount = 160,
                    ),
                ),
            )
            val checkpoint =
                harness.runs
                    .observe(runId)
                    .first()!!
                    .tracking
            var acquisitionStarts = 0
            val controller =
                harness.controller(
                    permissions =
                        FakePermissionStateProvider(harness.clock).apply {
                            updateOs { it.copy(location = LocationPermission.WHILE_IN_USE) }
                        },
                    locations =
                        object : LocationUpdates {
                            override fun fixes(onRegistered: () -> Unit): Flow<LocationFix> {
                                acquisitionStarts += 1
                                return emptyFlow()
                            }

                            override fun availability(): Flow<LocationAvailability> = emptyFlow()
                        },
                )
            val completions = mutableListOf<Id>()
            val results =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    harness.holder.finishedRun.filterNotNull().collect {
                        completions +=
                            it
                    }
                }
            val db = harness.databases.require()
            db.openHelper.writableDatabase.execSQL(
                "CREATE TRIGGER fail_recovery_finish BEFORE UPDATE OF ended_at ON runs WHEN NEW.ended_at IS NOT NULL " +
                    "BEGIN SELECT RAISE(ABORT, 'finish unavailable'); END",
            )
            try {
                controller.checkRecovery()
                if (!finishing) {
                    assertNotNull(controller.observeRecovery().first())
                    assertTrue(controller.recover(RecoveryDecision.FINISH) is DomainResult.Failure)
                }
                val failed = controller.closingRecovery.value
                assertNotNull(failed?.error)
                assertNull(controller.observeRecovery().first())
                assertNull(harness.holder.snapshot.value)
                assertNull(harness.holder.finishedRun.value)
                assertEquals(RunSessionState.FINISHING, store.active()!!.state)
                assertEquals(reason, store.active()!!.finishReason)
                assertEquals(
                    checkpoint,
                    harness.runs
                        .observe(runId)
                        .first()!!
                        .tracking,
                )
                // MainActivity와 ViewModel이 연달아 확인해도 오류를 지우거나 복구 선택을 다시 묻지 않는다.
                controller.checkRecovery()
                assertEquals(failed, controller.closingRecovery.value)
                db.openHelper.writableDatabase.execSQL("DROP TRIGGER fail_recovery_finish")

                // 기본 USER 요청으로 들어와도 복구 계획의 종료 이유를 유지한다.
                assertEquals(DomainResult.Success(Unit), controller.finish())
                yield()
                val saved = harness.runs.observe(runId).first()!!
                assertFalse(saved.inProgress)
                assertEquals(checkpoint.elapsedMs, saved.tracking.elapsedMs)
                assertEquals(checkpoint.movingMs, saved.tracking.movingMs)
                assertEquals(checkpoint.distanceMeters, saved.tracking.distanceMeters, 0.0)
                assertEquals(checkpoint.stepCount, saved.tracking.stepCount)
                assertEquals(session.lastCheckpointAt, saved.tracking.endedAt)
                assertEquals(reason.toEndReason(), saved.tracking.trackingEndReason)
                assertNull(store.active())
                assertNull(controller.closingRecovery.value)
                assertNull(harness.holder.snapshot.value)
                assertEquals(listOf(runId), completions)
                harness.holder.consumeFinished(runId)
                controller.checkRecovery()
                assertTrue(controller.finish() is DomainResult.Failure)
                yield()
                assertNull(harness.holder.finishedRun.value)
                assertEquals(listOf(runId), completions)
                assertEquals(0, acquisitionStarts)
            } finally {
                db.openHelper.writableDatabase.execSQL("DROP TRIGGER IF EXISTS fail_recovery_finish")
                results.cancel()
            }
        }
}
