package com.learnrun.core.data.tracking

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.port.SyncReason
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.fixtures.fake.RecordingSyncCoordinator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** S15P31E104-328: 일반 종료·재시도·복구가 공유하는 저장 경계의 sync 요청을 검사한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RunFinishSyncTest {
    private lateinit var store: TrackingStore

    @Before fun setUp() {
        store = TrackingStore()
    }

    @After fun tearDown() = store.close()

    @Test fun `종료 tracking과 outbox가 저장된 뒤 RUN_FINISHED를 한 번 요청한다`() =
        runTest {
            val id = store.startRun()
            val outboxBefore = store.account.outbox().size
            var committed = false
            val sync =
                RecordingSyncCoordinator { reason ->
                    assertEquals(SyncReason.RUN_FINISHED, reason)
                    runBlocking {
                        assertNotNull(
                            store.runs
                                .observe(id)
                                .first()!!
                                .tracking.endedAt,
                        )
                        assertEquals(outboxBefore + 1, store.account.outbox().size)
                    }
                    committed = true
                }
            val writer = RunCheckpointWriter(store.account.databases, store.runs, sync)
            assertEquals(DomainResult.Success(Unit), writer.finish(store.session(id), store.finished(id)))
            assertTrue(committed)
            assertEquals(listOf(SyncReason.RUN_FINISHED), sync.reasons)
        }

    @Test fun `종료 저장 실패에는 요청하지 않고 성공한 재시도에서만 요청한다`() =
        runTest {
            val id = store.startRun()
            assertEquals(DomainResult.Success(Unit), store.writer.checkpoint(store.session(id), null))
            store.account.failOn("outbox")
            assertTrue(store.writer.finish(store.session(id), store.finished(id)) is DomainResult.Failure)
            assertEquals(emptyList<SyncReason>(), store.sync.reasons)
            assertEquals(RunSessionState.FINISHING, store.writer.active()!!.state)
            store.account.clearFailures("outbox")
            assertEquals(DomainResult.Success(Unit), store.writer.finish(store.session(id), store.finished(id)))
            assertEquals(listOf(SyncReason.RUN_FINISHED), store.sync.reasons)
        }

    @Test fun `복구 시 이미 종료가 저장돼 있어도 남은 outbox 전송을 요청한다`() =
        runTest {
            val id = store.startRun()
            assertEquals(DomainResult.Success(Unit), store.runs.finish(id, store.finished(id)))
            assertEquals(DomainResult.Success(Unit), store.writer.finish(store.session(id), store.finished(id)))
            assertEquals(listOf(SyncReason.RUN_FINISHED), store.sync.reasons)
        }

    @Test fun `유효하지 않은 종료 값은 sync를 요청하지 않는다`() =
        runTest {
            val id = store.startRun()
            val invalid =
                store.finished(id).copy(
                    tracking =
                        store.runs
                            .observe(id)
                            .first()!!
                            .tracking,
                )
            assertTrue(store.writer.finish(store.session(id), invalid) is DomainResult.Failure)
            assertEquals(emptyList<SyncReason>(), store.sync.reasons)
        }

    @Test fun `짧은 기록은 sync를 요청해도 업로드 hold를 유지한다`() =
        runTest {
            val id = store.startRun()
            assertEquals(DomainResult.Success(Unit), store.writer.finish(store.session(id), store.finished(id), holdUpload = true))
            assertTrue(
                store.account.db
                    .runUploadHoldDao()
                    .exists(id.toString()),
            )
            assertEquals(listOf(SyncReason.RUN_FINISHED), store.sync.reasons)
        }
}
