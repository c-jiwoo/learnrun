package com.learnrun.core.data.db

import com.learnrun.core.data.db.entity.OutboxEntity
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.feedback.FeedbackTestRuns
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.domain.model.run.SyncState
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// T082: RunDao.markSyncedWithoutRunOutbox 경계. 등록 종류 행(010 반응)만 남아 PENDING에 묶인 run만 SYNCED로 되돌린다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RunSyncRepairDaoTest {
    private lateinit var account: TestAccount

    @Before
    fun setUp() {
        account = TestAccount.open()
    }

    @After
    fun tearDown() = account.close()

    @Test
    fun `run 영역 행은 모두 ack되고 등록 종류 행만 남은 PENDING run은 SYNCED로 되돌린다`() =
        runTest {
            run(STUCK)
            outbox(STUCK, OutboxKind.REGISTERED, "feedback-reaction")

            assertEquals(1, account.db.runDao().markSyncedWithoutRunOutbox())

            assertEquals(SyncState.SYNCED, state(STUCK))
        }

    @Test
    fun `run 영역 행이 남은 run은 등록 종류 행이 있어도 PENDING을 유지한다`() =
        runTest {
            run(UNSENT)
            outbox(UNSENT, OutboxKind.RUN, "report")
            outbox(UNSENT, OutboxKind.REGISTERED, "feedback-reaction")

            assertEquals(0, account.db.runDao().markSyncedWithoutRunOutbox())

            assertEquals(SyncState.PENDING, state(UNSENT))
        }

    @Test
    fun `outbox 행이 하나도 없는 PENDING run은 바꾸지 않는다`() =
        runTest {
            run(NO_ROWS)

            assertEquals(0, account.db.runDao().markSyncedWithoutRunOutbox())

            assertEquals(SyncState.PENDING, state(NO_ROWS))
        }

    @Test
    fun `짧은 기록 전송 보류로 run 영역 행을 남겨 둔 run은 PENDING을 유지한다`() =
        runTest {
            // 009 보류 중에는 start만 보내고 나머지 영역 행은 outbox에 남는다.
            run(HELD)
            account.db.openHelper.writableDatabase.execSQL(
                "INSERT INTO run_upload_holds (run_id, held_at) VALUES ('$HELD', 1792369200000)",
            )
            outbox(HELD, OutboxKind.RUN, "tracking")
            outbox(HELD, OutboxKind.RUN, "report")
            outbox(HELD, OutboxKind.REGISTERED, "feedback-reaction")

            assertEquals(0, account.db.runDao().markSyncedWithoutRunOutbox())

            assertEquals(SyncState.PENDING, state(HELD))
        }

    @Test
    fun `PENDING이 아닌 run은 등록 종류 행만 남아도 상태를 바꾸지 않는다`() =
        runTest {
            run(CONFLICTED, SyncState.CONFLICT)
            outbox(CONFLICTED, OutboxKind.REGISTERED, "feedback-reaction")

            assertEquals(0, account.db.runDao().markSyncedWithoutRunOutbox())

            assertEquals(SyncState.CONFLICT, state(CONFLICTED))
        }

    @Test
    fun `여러 run이 섞여 있으면 묶인 run만 바꾼다`() =
        runTest {
            run(STUCK)
            outbox(STUCK, OutboxKind.REGISTERED, "feedback-reaction")
            run(UNSENT)
            outbox(UNSENT, OutboxKind.RUN, "report")
            outbox(UNSENT, OutboxKind.REGISTERED, "feedback-reaction")
            run(NO_ROWS)

            assertEquals(1, account.db.runDao().markSyncedWithoutRunOutbox())

            assertEquals(SyncState.SYNCED, state(STUCK))
            assertEquals(SyncState.PENDING, state(UNSENT))
            assertEquals(SyncState.PENDING, state(NO_ROWS))
        }

    private suspend fun run(
        id: String,
        state: SyncState = SyncState.PENDING,
    ) {
        FeedbackTestRuns.insert(account, id)
        account.db.runDao().updateSyncState(id, state)
    }

    private suspend fun outbox(
        runId: String,
        kind: OutboxKind,
        section: String,
    ) {
        account.db.outboxDao().insert(
            OutboxEntity(
                mutationId = "$runId-$section",
                userId = account.userId.toString(),
                entityId = runId,
                kind = kind,
                section = section,
                baseRevision = 0,
                localRevision = 1,
                payload = "{}",
                state = SyncState.PENDING,
                attempts = 0,
                nextAttemptAt = null,
                lastError = null,
            ),
        )
    }

    private suspend fun state(id: String): SyncState? =
        account.db
            .runDao()
            .getRun(id)
            ?.syncState

    private companion object {
        const val STUCK = "bbbbbbbb-bbbb-4bbb-8bbb-000000000011"
        const val UNSENT = "bbbbbbbb-bbbb-4bbb-8bbb-000000000012"
        const val NO_ROWS = "bbbbbbbb-bbbb-4bbb-8bbb-000000000013"
        const val HELD = "bbbbbbbb-bbbb-4bbb-8bbb-000000000014"
        const val CONFLICTED = "bbbbbbbb-bbbb-4bbb-8bbb-000000000015"
    }
}
