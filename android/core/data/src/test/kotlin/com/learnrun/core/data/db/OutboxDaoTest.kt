package com.learnrun.core.data.db

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.dao.OutboxDao
import com.learnrun.core.data.db.entity.OutboxEntity
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.db.entity.SyncCursorEntity
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.SyncState
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OutboxDaoTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: LearnRunDatabase
    private lateinit var outboxDao: OutboxDao

    @Before
    fun setUp() {
        db =
            Room
                .inMemoryDatabaseBuilder(context, LearnRunDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        outboxDao = db.outboxDao()
    }

    @After
    fun tearDown() = db.close()

    private companion object {
        val FAR_FUTURE: Instant = Instant.parse("2100-01-01T00:00:00Z")
    }

    private fun mutation(
        n: Int,
        entityId: Id = RunFixtures.runId(1),
        kind: OutboxKind = OutboxKind.RUN,
        state: SyncState = SyncState.PENDING,
        nextAttemptAt: Instant? = null,
    ) = OutboxEntity(
        mutationId = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-%012d".format(n)).toString(),
        userId = RunFixtures.USER_ID.toString(),
        entityId = entityId.toString(),
        kind = kind,
        section = "start",
        baseRevision = 0,
        localRevision = 1,
        payload = """{"kind":"ASSESSMENT"}""",
        state = state,
        attempts = 0,
        nextAttemptAt = nextAttemptAt,
        lastError = null,
    )

    @Test
    fun `run 저장과 outbox 추가는 한 트랜잭션으로 함께 커밋된다`() =
        runTest {
            val record = RunFixtures.fullIntervalRun()

            db.withTransaction {
                db.runDao().upsertAggregate(record.toAggregate())
                outboxDao.insert(mutation(1, record.id))
            }

            assertEquals(
                record.id.toString(),
                db
                    .runDao()
                    .getAggregate(record.id.toString())!!
                    .run.id,
            )
            assertEquals(1, outboxDao.listByEntity(record.id.toString()).size)
        }

    @Test
    fun `outbox 추가가 실패하면 run 저장도 되돌린다`() =
        runTest {
            val record = RunFixtures.fullIntervalRun()
            outboxDao.insert(mutation(1, RunFixtures.runId(99)))

            assertThrows(Exception::class.java) {
                kotlinx.coroutines.runBlocking {
                    db.withTransaction {
                        db.runDao().upsertAggregate(record.toAggregate())
                        // 같은 mutationId라 PK 충돌로 실패한다.
                        outboxDao.insert(mutation(1, record.id))
                    }
                }
            }

            assertNull(db.runDao().getAggregate(record.id.toString()))
            assertTrue(outboxDao.listByEntity(record.id.toString()).isEmpty())
        }

    @Test
    fun `보낼 항목은 넣은 순서대로 나오고 재시도 대기 시각 전 항목은 빠진다`() =
        runTest {
            val now = Instant.parse("2026-10-19T10:00:00Z")
            outboxDao.insert(mutation(3))
            outboxDao.insert(mutation(1, state = SyncState.RETRY, nextAttemptAt = now.plusSeconds(60)))
            outboxDao.insert(mutation(2, state = SyncState.RETRY, nextAttemptAt = now.minusSeconds(1)))
            outboxDao.insert(mutation(4, state = SyncState.CONFLICT))

            val ready = outboxDao.listReady(now).map { it.mutationId.takeLast(1) }

            assertEquals(listOf("3", "2"), ready)
        }

    @Test
    fun `본문 없이 읽는 목록과 종류 영역 id별 목록은 넣은 순서를 지킨다`() =
        runTest {
            outboxDao.insert(mutation(3))
            outboxDao.insert(mutation(1, kind = OutboxKind.WEIGHT))
            outboxDao.insert(mutation(2, state = SyncState.CONFLICT).copy(section = "tracking"))
            outboxDao.insert(mutation(4, kind = OutboxKind.PROFILE))

            val headers = outboxDao.listHeaders()

            assertEquals(listOf("3", "1", "2", "4"), headers.map { it.mutationId.takeLast(1) })
            assertEquals(SyncState.CONFLICT, headers[2].state)
            assertEquals("tracking", headers[2].section)
            assertEquals(4, outboxDao.count())
            assertEquals(
                listOf("1", "4"),
                outboxDao.listByKinds(listOf(OutboxKind.WEIGHT, OutboxKind.PROFILE)).map { it.mutationId.takeLast(1) },
            )
            assertEquals(listOf("2"), outboxDao.listBySection("tracking").map { it.mutationId.takeLast(1) })
            // 없는 id는 빠지고, 요청 순서가 아니라 넣은 순서로 돌려준다.
            val picked = outboxDao.getAll(listOf(mutation(4).mutationId, mutation(9).mutationId, mutation(3).mutationId))
            assertEquals(listOf("3", "4"), picked.map { it.mutationId.takeLast(1) })
            assertEquals(mutation(3).payload, picked.first().payload)
        }

    @Test
    fun `프로세스 재시작 때 SYNCING을 PENDING으로 되돌린다`() =
        runTest {
            outboxDao.insert(mutation(1, state = SyncState.SYNCING))
            outboxDao.insert(mutation(2, state = SyncState.CONFLICT))

            assertEquals(1, outboxDao.recoverSyncing())

            assertEquals(SyncState.PENDING, outboxDao.get(mutation(1).mutationId)!!.state)
            assertEquals(SyncState.CONFLICT, outboxDao.get(mutation(2).mutationId)!!.state)
        }

    @Test
    fun `ack 반영과 outbox 삭제·cursor 갱신을 한 트랜잭션으로 묶을 수 있다`() =
        runTest {
            outboxDao.insert(mutation(1))

            db.withTransaction {
                outboxDao.delete(mutation(1).mutationId)
                db.syncCursorDao().upsert(SyncCursorEntity(RunFixtures.USER_ID.toString(), SyncCursorEntity.STREAM_RUNS, "c-1", null))
            }

            assertNull(outboxDao.get(mutation(1).mutationId))
            assertEquals("c-1", db.syncCursorDao().get(RunFixtures.USER_ID.toString(), SyncCursorEntity.STREAM_RUNS)!!.cursor)
        }

    @Test
    fun `계정별 DB 파일은 서로 보이지 않고 잠근 뒤에는 열 수 없다`() =
        runTest {
            val provider = UserDatabaseProvider(context)
            val userA = Id(UUID.fromString("cccccccc-cccc-4ccc-8ccc-000000000001"))
            val userB = Id(UUID.fromString("cccccccc-cccc-4ccc-8ccc-000000000002"))
            try {
                val dbA = provider.open(userA)
                dbA.outboxDao().insert(mutation(1))
                assertEquals(userA, provider.currentUserId())

                val dbB = provider.open(userB)
                assertNotSame(dbA, dbB)
                assertFalse(dbA.isOpen)
                assertTrue(dbB.outboxDao().listReady(FAR_FUTURE).isEmpty())

                provider.lock()
                assertNull(provider.currentOrNull())
                assertThrows(IllegalStateException::class.java) { provider.require() }

                val reopenedA = provider.open(userA)
                assertEquals(1, reopenedA.outboxDao().listReady(FAR_FUTURE).size)
            } finally {
                provider.delete(userA)
                provider.delete(userB)
            }
            assertFalse(context.getDatabasePath(UserDatabaseProvider.fileName(userA)).exists())
        }
}
