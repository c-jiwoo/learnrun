package com.learnrun.core.data.records

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.entity.run.RunSyncColumns
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.network.FoundationApi
import com.learnrun.core.data.repository.ConsentRepositoryImpl
import com.learnrun.core.data.repository.RunCompletionNotifier
import com.learnrun.core.data.repository.RunRepositoryImpl
import com.learnrun.core.data.sync.ConsentDocumentStore
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.data.sync.saveServerRun
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.port.CompletionOrigin
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.domain.records.ViewOrigin
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.records.RecordsScenario
import com.learnrun.core.fixtures.records.RecordsScenarios
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RecordsAccountStorageTest {
    // Robolectric은 메서드 이름을 임시 경로에 넣는다. Windows의 DB 경로 길이 제한 안에 두도록 짧게 쓴다.
    @Test
    fun `RESTORE_REOPEN persists origins`() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val provider =
                UserDatabaseProvider(context) { ctx, name ->
                    Room
                        .databaseBuilder(ctx, LearnRunDatabase::class.java, name)
                        .allowMainThreadQueries()
                        .setQueryExecutor { it.run() }
                        .setTransactionExecutor { it.run() }
                        .build()
                }
            val owner = RecordsScenarios.OWNER
            val other = RecordsScenarios.OTHER_OWNER
            val clock = RecordsScenarios.clock()
            val ids = SeededIdGenerator(26023)
            val outbox = OutboxWriter(ids)
            val api =
                Proxy.newProxyInstance(FoundationApi::class.java.classLoader, arrayOf(FoundationApi::class.java)) { _, method, _ ->
                    error("No network during restore recovery: ${method.name}")
                } as FoundationApi
            val consents = ConsentRepositoryImpl(provider, outbox, clock, ids, ConsentDocumentStore(api))
            val runs = RunRepositoryImpl(provider, outbox, clock, ids, RunCompletionNotifier(), consents)
            val seen = ResultSeenRepositoryImpl(provider, clock)
            val fixture = RecordsScenarios.generate(RecordsScenario.LIST_ORDER)
            val restored = fixture.foundation.runs[0]
            val local = fixture.foundation.runs[1]
            val watch = fixture.foundation.runs[2]
            val legacy = fixture.foundation.runs[3]
            try {
                val db = provider.open(owner)
                db.withTransaction { db.saveServerRun(restored, RunSyncColumns.NEW, null) }
                for ((run, origin) in listOf(local to CompletionOrigin.LOCAL_FINISH, watch to CompletionOrigin.WATCH_TRANSFER)) {
                    db.runDao().upsertAggregate(run.copy(tracking = run.tracking.copy(endedAt = null)).toAggregate())
                    assertEquals(DomainResult.Success(Unit), runs.finish(run.id, TrackingResult(run.tracking), origin))
                    db.withTransaction {
                        val previous = db.runDao().getAggregate(run.id.toString())
                        db.saveServerRun(run, RunSyncColumns.NEW, previous)
                    }
                }
                db.runDao().upsertAggregate(legacy.copy(syncState = com.learnrun.core.domain.model.run.SyncState.SYNCED).toAggregate())
                db.openHelper.writableDatabase.execSQL(
                    "CREATE TRIGGER fail_seen BEFORE INSERT ON run_result_views BEGIN SELECT RAISE(ABORT, 'test failure'); END",
                )
                RunCompletedSubscriber(runs, provider, clock, backgroundScope).install()
                runCurrent()
                advanceTimeBy(2_000)
                runCurrent()
                assertTrue(restored.id in seen.observeNewResultIds().first())
                db.openHelper.writableDatabase.execSQL("DROP TRIGGER fail_seen")
                provider.lock()
                runCurrent()
                val otherDb = provider.open(other)
                otherDb.runDao().upsertAggregate(restored.copy(userId = other).toAggregate())
                // 이전 계정의 지연 이벤트도 같은 id의 다른 계정을 열람 처리하지 않는다.
                runs.notifyRestoredCompleted(restored.id)
                runCurrent()
                assertTrue(restored.id in seen.observeNewResultIds().first())
                provider.lock()
                runCurrent()
                val reopened = provider.open(owner)
                runCurrent()
                assertEquals(setOf(local.id, watch.id, legacy.id), seen.observeNewResultIds().first())
                assertEquals(ViewOrigin.RESTORE, reopened.runResultViewDao().get(owner.toString(), restored.id.toString())?.origin)
                assertEquals(CompletionOrigin.LOCAL_FINISH, reopened.runCompletionOriginDao().get(local.id.toString())?.origin)
                assertEquals(CompletionOrigin.WATCH_TRANSFER, reopened.runCompletionOriginDao().get(watch.id.toString())?.origin)
                reopened.runDao().deleteRun(restored.id.toString())
                assertNull(reopened.runCompletionOriginDao().get(restored.id.toString()))
                assertNull(reopened.runResultViewDao().get(owner.toString(), restored.id.toString()))
            } finally {
                provider.delete(owner)
                provider.delete(other)
            }
        }

    @Test
    fun `SEEN_ACCOUNT persists views`() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val databases = UserDatabaseProvider(context)
            val first = RecordsScenarios.OWNER
            val second = RecordsScenarios.OTHER_OWNER
            val seen = ResultSeenRepositoryImpl(databases, RecordsScenarios.clock())
            val run =
                RecordsScenarios
                    .generate(RecordsScenario.NEW_RESULT)
                    .foundation.runs
                    .last()
            try {
                val db = databases.open(first)
                db.runDao().upsertAggregate(run.toAggregate())
                assertTrue(run.id in seen.observeNewResultIds().first())
                assertEquals(DomainResult.Success(Unit), seen.markSeen(run.id, ViewOrigin.RESULT_SCREEN))
                val saved = db.runResultViewDao().get(first.toString(), run.id.toString())!!
                databases.lock()
                assertTrue(seen.observeNewResultIds().first().isEmpty())
                assertTrue(seen.markSeen(run.id, ViewOrigin.RECORD_DETAIL) is DomainResult.Failure)
                val otherDb = databases.open(second)
                // 다른 계정 DB의 같은 식별자와도 열람 상태를 공유하지 않는다.
                otherDb.runDao().upsertAggregate(run.copy(userId = second).toAggregate())
                assertTrue(run.id in seen.observeNewResultIds().first())
                assertNull(otherDb.runResultViewDao().get(second.toString(), run.id.toString()))
                databases.lock()
                val reopened = databases.open(first)
                assertEquals(saved, reopened.runResultViewDao().get(first.toString(), run.id.toString()))
                assertFalse(run.id in seen.observeNewResultIds().first())
                databases.delete(first)
                assertFalse(context.getDatabasePath(UserDatabaseProvider.fileName(first)).exists())
                assertTrue(seen.observeNewResultIds().first().isEmpty())
                databases.open(first)
                assertTrue(seen.observeNewResultIds().first().isEmpty())
            } finally {
                databases.delete(first)
                databases.delete(second)
            }
        }
}
