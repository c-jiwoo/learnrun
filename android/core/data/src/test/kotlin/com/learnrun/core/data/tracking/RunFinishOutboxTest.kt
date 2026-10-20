package com.learnrun.core.data.tracking

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.RunSessionState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// T030: 종료 저장이 실패하면 세션 행을 FINISHING으로 남기고, 다시 확정해도 tracking outbox는 1건이다(FR-004).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RunFinishOutboxTest {
    private lateinit var store: TrackingStore

    @Before
    fun setUp() {
        store = TrackingStore()
    }

    @After
    fun tearDown() = store.close()

    @Test
    fun `종료 저장이 실패하면 FINISHING으로 남고 다시 확정해도 tracking outbox는 1건이다`() =
        runTest {
            val runId = store.startRun()
            store.account.db
                .runSessionDao()
                .insert(store.session(runId).toEntity())
            store.writer.checkpoint(store.session(runId, 10_000), store.patch(0..9))
            val tracking =
                store.runs.observe(runId).first()!!.tracking.copy(
                    endedAt = store.clock.now().plusSeconds(10),
                    trackingEndReason = TrackingEndReason.USER,
                )
            val session = store.session(runId, 10_000).copy(finishReason = FinishReason.USER)
            store.account.failOn("runs", "UPDATE")

            val failed = store.writer.finish(session, TrackingResult(tracking))

            assertTrue(failed is DomainResult.Failure)
            assertEquals(RunSessionState.FINISHING, store.writer.active()!!.state)
            assertTrue(
                store.runs
                    .observe(runId)
                    .first()!!
                    .inProgress,
            )

            store.account.clearFailures("runs", "UPDATE")
            assertEquals(DomainResult.Success(Unit), store.writer.finish(session, TrackingResult(tracking)))
            // 지난번에 확정 뒤 행만 못 지운 경우처럼 한 번 더 불러도 확정은 다시 하지 않는다.
            assertEquals(DomainResult.Success(Unit), store.writer.finish(session, TrackingResult(tracking)))

            assertNull(store.writer.active())
            assertEquals(
                TrackingEndReason.USER,
                store.runs
                    .observe(runId)
                    .first()!!
                    .tracking.trackingEndReason,
            )
            val trackingOutbox = store.account.outbox().filter { it.entityId == runId.toString() && it.section == "tracking" }
            assertEquals(1, trackingOutbox.size)
        }
}
