package com.learnrun.core.data.sync

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.repository.ProfileRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.repository.transact
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.SyncReason
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.RecordingSyncCoordinator
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** T188: outbox에 새 행이 커밋되면 LOCAL_CHANGE 전송을 요청하고, 커밋 전·롤백·전송 결과 반영에는 요청하지 않는다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OutboxSyncTriggerTest {
    private val clock = FixedClock(RunFixtures.START, RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(188)
    private val outbox = OutboxWriter(ids)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var account: TestAccount
    private lateinit var sync: RecordingSyncCoordinator

    @Before
    fun setUp() {
        account = TestAccount.open()
        sync = RecordingSyncCoordinator()
        OutboxSyncTrigger(account.databases, sync, scope).install()
        // 빈 outbox의 첫 관찰은 요청하지 않는다. 관찰이 붙을 때까지 기다린다.
        runBlocking { delay(SETTLE_MS) }
    }

    @After
    fun tearDown() {
        scope.cancel()
        account.close()
    }

    private val weight = ProfilePatch(currentWeightKg = Patch.Set(61.5))

    @Test
    fun `프로필 변경이 outbox에 저장되면 LOCAL_CHANGE 전송을 한 번 요청한다`() =
        runBlocking {
            val repository = ProfileRepositoryImpl(account.databases, outbox, clock, ids)
            assertTrue(repository.patch(weight) is DomainResult.Success)

            awaitReasons(1)
            assertEquals(listOf(SyncReason.LOCAL_CHANGE), sync.reasons)
            assertEquals(1, account.outbox().size)
        }

    @Test
    fun `트랜잭션이 커밋된 뒤에 요청하고 한 트랜잭션의 여러 행은 한 번만 요청한다`() =
        runBlocking {
            val db = account.db
            val inserted = CompletableDeferred<Unit>()
            val commit = CompletableDeferred<Unit>()
            val write =
                async(Dispatchers.IO) {
                    db.transact {
                        outbox.profile(db, account.userId, weight)
                        outbox.profile(db, account.userId, ProfilePatch(weeklyFrequency = Patch.Set(3)))
                        inserted.complete(Unit)
                        commit.await()
                        DomainResult.Success(Unit)
                    }
                }
            inserted.await()
            delay(SETTLE_MS)
            assertEquals(emptyList<SyncReason>(), sync.reasons)

            commit.complete(Unit)
            assertEquals(DomainResult.Success(Unit), write.await())
            awaitReasons(1)
            delay(SETTLE_MS)
            assertEquals(listOf(SyncReason.LOCAL_CHANGE), sync.reasons)
        }

    @Test
    fun `롤백된 outbox 쓰기는 요청하지 않는다`() =
        runBlocking {
            val db = account.db
            val result =
                db.transact<Unit> {
                    outbox.profile(db, account.userId, weight)
                    DomainResult.Failure(DomainError.Validation("TEST"))
                }
            assertTrue(result is DomainResult.Failure)
            delay(SETTLE_MS)
            assertEquals(0, account.outbox().size)
            assertEquals(emptyList<SyncReason>(), sync.reasons)
        }

    @Test
    fun `전송 결과 반영과 삭제는 요청하지 않고 그 뒤 새 행은 다시 요청한다`() =
        runBlocking {
            val db = account.db
            db.transact { DomainResult.Success(outbox.profile(db, account.userId, weight)) }
            awaitReasons(1)
            val row = account.outbox().single()

            // SyncCoordinatorImpl이 보내는 동안·보낸 뒤 하는 쓰기
            db.outboxDao().updateState(row.mutationId, SyncState.SYNCING, 1, null, null)
            db.outboxDao().recoverSyncing()
            db.outboxDao().delete(row.mutationId)
            delay(SETTLE_MS)
            assertEquals(listOf(SyncReason.LOCAL_CHANGE), sync.reasons)

            db.transact { DomainResult.Success(outbox.profile(db, account.userId, weight)) }
            awaitReasons(2)
            assertEquals(List(2) { SyncReason.LOCAL_CHANGE }, sync.reasons)
        }

    @Test
    fun `계정 DB가 열릴 때 남아 있던 행은 한 번 요청한다`() =
        runBlocking {
            val db = account.db
            db.transact { DomainResult.Success(outbox.profile(db, account.userId, weight)) }
            awaitReasons(1)

            // 같은 DB를 새로 관찰하기 시작한 경우(프로세스 재시작·계정 DB 다시 열기)
            val other = RecordingSyncCoordinator()
            OutboxSyncTrigger(account.databases, other, scope).install()
            withTimeout(TIMEOUT_MS) { while (other.reasons.isEmpty()) delay(POLL_MS) }
            delay(SETTLE_MS)
            assertEquals(listOf(SyncReason.LOCAL_CHANGE), other.reasons)
        }

    @Test
    fun `요청이 한 번 실패해도 관찰을 이어 가고 다음 새 행은 다시 요청한다`() =
        runBlocking {
            var calls = 0
            val flaky =
                RecordingSyncCoordinator {
                    calls++
                    if (calls == 1) throw IllegalStateException("enqueue failed")
                }
            OutboxSyncTrigger(account.databases, flaky, scope).install()
            delay(SETTLE_MS)

            val db = account.db
            db.transact { DomainResult.Success(outbox.profile(db, account.userId, weight)) }
            withTimeout(TIMEOUT_MS) { while (flaky.reasons.isEmpty()) delay(POLL_MS) }

            db.transact { DomainResult.Success(outbox.profile(db, account.userId, weight)) }
            withTimeout(TIMEOUT_MS) { while (flaky.reasons.size < 2) delay(POLL_MS) }
            assertEquals(List(2) { SyncReason.LOCAL_CHANGE }, flaky.reasons)
        }

    private suspend fun awaitReasons(count: Int) {
        withTimeout(TIMEOUT_MS) { while (sync.reasons.size < count) delay(POLL_MS) }
    }

    private companion object {
        const val TIMEOUT_MS = 5_000L
        const val POLL_MS = 20L
        const val SETTLE_MS = 300L
    }
}
