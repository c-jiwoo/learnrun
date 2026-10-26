package com.learnrun.core.data.records

import androidx.room.withTransaction
import app.cash.turbine.test
import com.learnrun.core.data.db.entity.run.RunCompletionOriginEntity
import com.learnrun.core.data.db.entity.run.RunSyncColumns
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.repository.RunCompletionNotifier
import com.learnrun.core.data.repository.RunRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RunCompletedSubscriberTest {
    private lateinit var account: TestAccount
    private lateinit var runs: RunRepositoryImpl
    private lateinit var seen: ResultSeenRepositoryImpl

    @Before fun setUp() {
        account = TestAccount.open(RecordsScenarios.OWNER)
        val clock = RecordsScenarios.clock()
        val ids = SeededIdGenerator(26023)
        val outbox = OutboxWriter(ids)
        runs = RunRepositoryImpl(account.databases, outbox, clock, ids, RunCompletionNotifier(), account.consents(outbox, clock, ids))
        seen = ResultSeenRepositoryImpl(account.databases, clock)
    }

    @After fun tearDown() = account.close()

    @Test fun `NEW_RESULT actual restore events persist one RESTORE row with idempotent installation`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.NEW_RESULT)
            account.db.seedRecords(fixture)
            val run = fixture.foundation.runs.last()
            val subscriber = RunCompletedSubscriber(runs, account.databases, RecordsScenarios.clock(), backgroundScope)
            subscriber.install()
            subscriber.install()
            seen.observeNewResultIds().test {
                assertTrue(run.id in awaitItem())
                account.db.runCompletionOriginDao().insertIfAbsent(
                    RunCompletionOriginEntity(run.id.toString(), CompletionOrigin.SYNC_RESTORE),
                )
                runs.notifyRestoredCompleted(run.id)
                assertFalse(run.id in awaitItem())
                runs.notifyRestoredCompleted(run.id)
                runCurrent()
                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
            val row = account.db.runResultViewDao().get(account.userId.toString(), run.id.toString())!!
            assertEquals(ViewOrigin.RESTORE, row.origin)
            assertEquals(row, account.db.runResultViewDao().get(account.userId.toString(), run.id.toString()))
        }

    @Test fun `NEW_RESULT local and watch finishes remain new and failed finish creates no seen row`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.LIST_ORDER)
            val subscriber = RunCompletedSubscriber(runs, account.databases, RecordsScenarios.clock(), backgroundScope)
            subscriber.install()
            for ((origin, run) in listOf(CompletionOrigin.LOCAL_FINISH, CompletionOrigin.WATCH_TRANSFER).zip(fixture.foundation.runs)) {
                account.db.runDao().upsertAggregate(run.copy(tracking = run.tracking.copy(endedAt = null)).toAggregate())
                assertEquals(DomainResult.Success(Unit), runs.finish(run.id, TrackingResult(run.tracking), origin))
                runCurrent()
                assertTrue(run.id in seen.observeNewResultIds().first())
                assertNull(account.db.runResultViewDao().get(account.userId.toString(), run.id.toString()))
                assertTrue(runs.finish(run.id, TrackingResult(run.tracking), origin) is DomainResult.Failure)
            }
        }

    @Test fun `RESTORE_ISOLATION ignores foreign runs and locked account events`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.NEW_RESULT)
            account.db.seedRecords(fixture)
            val foreign = fixture.otherUser.runs.last()
            account.db.runDao().upsertAggregate(foreign.toAggregate())
            account.db.runCompletionOriginDao().insertIfAbsent(
                RunCompletionOriginEntity(foreign.id.toString(), CompletionOrigin.SYNC_RESTORE),
            )
            RunCompletedSubscriber(runs, account.databases, RecordsScenarios.clock(), backgroundScope).install()
            runs.notifyRestoredCompleted(foreign.id)
            runCurrent()
            assertNull(account.db.runResultViewDao().get(foreign.userId.toString(), foreign.id.toString()))
            account.databases.lock()
            runs.notifyRestoredCompleted(
                fixture.foundation.runs
                    .last()
                    .id,
            )
            runCurrent()
            assertTrue(seen.observeNewResultIds().first().isEmpty())
        }

    @Test fun `RESTORE_RECOVERY persisted server completion without hot event is seen on install`() =
        runTest {
            val run =
                RecordsScenarios
                    .generate(RecordsScenario.NEW_RESULT)
                    .foundation.runs
                    .last()
            account.db.withTransaction { account.db.saveServerRun(run, RunSyncColumns.NEW, null) }
            assertTrue(run.id in seen.observeNewResultIds().first())
            RunCompletedSubscriber(runs, account.databases, RecordsScenarios.clock(), backgroundScope).install()
            runCurrent()
            assertFalse(run.id in seen.observeNewResultIds().first { run.id !in it })
            assertEquals(
                ViewOrigin.RESTORE,
                account.db
                    .runResultViewDao()
                    .get(account.userId.toString(), run.id.toString())
                    ?.origin,
            )
        }

    @Test fun `RESTORE_RETRY failed view write stays pending and is retried within the open account`() =
        runTest {
            val run =
                RecordsScenarios
                    .generate(RecordsScenario.NEW_RESULT)
                    .foundation.runs
                    .last()
            account.db.withTransaction { account.db.saveServerRun(run, RunSyncColumns.NEW, null) }
            account.failOn("run_result_views")
            RunCompletedSubscriber(runs, account.databases, RecordsScenarios.clock(), backgroundScope).install()
            runCurrent()
            assertTrue(run.id in seen.observeNewResultIds().first())
            assertEquals(
                CompletionOrigin.SYNC_RESTORE,
                account.db
                    .runCompletionOriginDao()
                    .get(run.id.toString())
                    ?.origin,
            )
            account.clearFailures("run_result_views")
            advanceTimeBy(1_000)
            runCurrent()
            assertFalse(run.id in seen.observeNewResultIds().first { run.id !in it })
        }
}
