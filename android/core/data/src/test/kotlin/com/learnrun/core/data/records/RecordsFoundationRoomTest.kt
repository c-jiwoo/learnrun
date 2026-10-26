package com.learnrun.core.data.records

import app.cash.turbine.test
import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.entity.run.RunCadenceSampleEntity
import com.learnrun.core.data.db.entity.run.RunPauseEntity
import com.learnrun.core.data.db.entity.run.RunSyncColumns
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.RunKind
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RecordsFoundationRoomTest {
    private lateinit var account: TestAccount
    private lateinit var projector: CadenceSummaryProjector
    private val userId = RunFixtures.USER_ID.toString()
    private val runId = RunFixtures.runId(1).toString()

    @Before
    fun setUp() {
        account = TestAccount.open()
        projector = CadenceSummaryProjector(account.db)
    }

    @After
    fun tearDown() = account.close()

    @Test
    fun `COMPLETED_VIEW includes measurements and unsynced runs once and excludes active and other users`() =
        runTest {
            val base = RunFixtures.fullIntervalRun().toAggregate()
            account.db.runDao().upsertAggregate(base)
            account.db.runDao().upsertAggregate(base)
            val measurement = base.run.copy(id = "measurement", kind = RunKind.ASSESSMENT)
            account.db.runDao().upsertRun(measurement)
            account.db.runDao().upsertRun(base.run.copy(id = "active", tracking = base.run.tracking.copy(endedAt = null)))
            account.db.runDao().upsertRun(base.run.copy(id = "foreign", userId = "other-user"))

            val rows = account.db.completedRecordsDao().getAll(userId)
            assertEquals(setOf(runId, "measurement"), rows.map { it.run.id }.toSet())
            assertEquals(2, rows.size)
            assertEquals(base.run, rows.single { it.run.id == runId }.run)
            assertEquals(measurement, rows.single { it.run.id == "measurement" }.run)
        }

    @Test
    fun `CADENCE_REVISION refreshes local and server changes and deletes obsolete summaries`() =
        runTest {
            seed(1, 2, 160.0)
            assertEquals(160.0, projector.refresh(userId, runId)!!.avgSpm, 0.0)

            // max(server, local)은 여전히 2다. 최댓값만 비교하면 이전 요약이 남는다.
            seed(2, 2, 180.0)
            assertNull(account.db.runCadenceSummaryDao().getCurrent(userId, runId))
            assertEquals(180.0, projector.refresh(userId, runId)!!.avgSpm, 0.0)
            seed(2, 3, 200.0)
            assertEquals(200.0, projector.refresh(userId, runId)!!.avgSpm, 0.0)

            seed(3, 3, null)
            assertNull(projector.refresh(userId, runId))
            account.db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM run_cadence_summaries").use {
                assertTrue(it.moveToFirst())
                assertEquals(0, it.getInt(0))
            }
        }

    @Test
    fun `CADENCE_ISOLATION cannot read or replace another users summary and run deletion cascades`() =
        runTest {
            seed(1, 1, 160.0)
            val before = projector.refresh(userId, runId)
            assertNull(projector.refresh("other-user", runId))
            assertNull(account.db.runCadenceSummaryDao().getCurrent("other-user", runId))
            assertEquals(before, account.db.runCadenceSummaryDao().getCurrent(userId, runId))
            account.db.runDao().deleteRun(runId)
            assertNull(projector.refresh(userId, runId))
            account.db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM run_cadence_summaries").use {
                assertTrue(it.moveToFirst())
                assertEquals(0, it.getInt(0))
            }
        }

    @Test
    fun `CADENCE_OBSERVE projects late samples and invalidates when a new revision has none`() =
        runTest {
            seed(0, 0, null)
            projector.observe(userId, runId).test {
                assertNull(awaitItem())
                seed(1, 0, 170.0)
                assertEquals(170.0, awaitItem()!!.avgSpm, 0.0)
                seed(2, 0, null)
                assertNull(awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `NO_CADENCE one sample and long gaps leave no row`() =
        runTest {
            seed(1, 1, null)
            val dao = account.db.runDao()
            dao.insertCadenceSamples(listOf(sample(0, 0, 160.0)))
            assertNull(projector.refresh(userId, runId))
            dao.insertCadenceSamples(listOf(sample(1, 11, 180.0)))
            assertNull(projector.refresh(userId, runId))
        }

    @Test
    fun `CADENCE_PAUSE stored pauses exclude the entire overlapping interval`() =
        runTest {
            val aggregate = RunFixtures.fullIntervalRun().toAggregate()
            account.db.runDao().upsertAggregate(
                aggregate.copy(
                    cadenceSamples = listOf(sample(0, 0, 100.0), sample(1, 10, 180.0), sample(2, 20, 200.0)),
                    pauses =
                        listOf(
                            RunPauseEntity(runId, 0, RunFixtures.START.plusSeconds(4), RunFixtures.START.plusSeconds(5), PauseKind.AUTO),
                        ),
                ),
            )
            val summary = projector.refresh(userId, runId)!!
            assertEquals(10_000L, summary.validMs)
            assertEquals(180.0, summary.avgSpm, 0.0)
        }

    private suspend fun seed(
        serverRevision: Long,
        localRevision: Long,
        spm: Double?,
    ) {
        val aggregate =
            RunFixtures.fullIntervalRun().toAggregate(
                RunSyncColumns.NEW.copy(trackingRevision = serverRevision, trackingLocalRevision = localRevision),
            )
        account.db.runDao().upsertAggregate(
            aggregate.copy(
                cadenceSamples = if (spm == null) emptyList() else listOf(sample(0, 0, spm), sample(1, 10, spm)),
                pauses = emptyList(),
            ),
        )
    }

    private fun sample(
        seq: Int,
        seconds: Long,
        spm: Double,
    ) = RunCadenceSampleEntity(runId, seq, RunFixtures.START.plusSeconds(seconds), spm, CadenceSource.PHONE)
}
