package com.learnrun.core.data.records

import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.fixtures.records.RecordsScenario
import com.learnrun.core.fixtures.records.RecordsScenarios
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AlbumDaoTest {
    private lateinit var account: TestAccount
    private val owner = RecordsScenarios.OWNER.toString()
    private val from = LocalDate.of(2026, 10, 1)
    private val until = from.plusMonths(1)

    @Before fun setUp() {
        account = TestAccount.open(RecordsScenarios.OWNER)
    }

    @After fun tearDown() = account.close()

    @Test fun `ALBUM_8 uses eight distinct stored dates`() =
        runTest {
            account.db.seedRecords(RecordsScenarios.generate(RecordsScenario.ALBUM_8))
            assertEquals((23 downTo 16).map { from.withDayOfMonth(it) }, dates())
        }

    @Test fun `ALBUM_17 pages dates without dropping second run or September`() =
        runTest {
            account.db.seedRecords(RecordsScenarios.generate(RecordsScenario.ALBUM_17))
            assertEquals(16, dates().size)
            assertEquals(listOf(from.withDayOfMonth(7)), dates(1))
            assertEquals(
                listOf("2026-10", "2026-09"),
                account.db
                    .recordsDao()
                    .observeAlbumMonths(owner)
                    .first(),
            )
            val rows =
                account.db
                    .recordsDao()
                    .observeAlbumRuns(owner, from, until, 0)
                    .first()
            assertEquals(2, rows.count { it.localDate == from.withDayOfMonth(21) })
            assertEquals(rows.sortedWith(compareBy({ it.localDate.unaryMinusForTest() }, { it.startedAt }, { it.id })), rows)
        }

    @Test fun `ALBUM_TWO_RUNS and EMPTY_MONTH include unsynced assessments exclude active and foreign`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.ALBUM_TWO_RUNS)
            account.db.seedRecords(fixture)
            val base =
                fixture.foundation.runs
                    .first()
                    .toAggregate()
                    .run
            account.db.runDao().upsertRun(
                base.copy(
                    id = "stored-date",
                    kind = com.learnrun.core.domain.model.run.RunKind.ASSESSMENT,
                    syncState = com.learnrun.core.domain.model.run.SyncState.RETRY,
                    startedAt = Instant.parse("2026-10-01T00:30:00Z"),
                    start =
                        base.start.copy(
                            localDate = from.minusDays(1),
                            zoneId = ZoneId.of("America/Los_Angeles"),
                            belongingWeek = LocalDate.of(2026, 9, 28),
                        ),
                    tracking = base.tracking.copy(endedAt = Instant.parse("2026-10-01T00:40:00Z")),
                ),
            )
            account.db.runDao().upsertRun(base.copy(id = "active", tracking = base.tracking.copy(endedAt = null)))
            fixture.otherUser.runs.forEach { account.db.runDao().upsertAggregate(it.toAggregate()) }
            assertEquals(listOf(from.withDayOfMonth(21)), dates())
            assertEquals(1, account.db.recordsDao().countAlbumDays(owner, from.minusMonths(1), from))
            assertEquals(
                2,
                account.db
                    .recordsDao()
                    .observeAlbumRuns(owner, from, until, 0)
                    .first()
                    .size,
            )
            assertEquals(
                emptyList<LocalDate>(),
                account.db
                    .recordsDao()
                    .observeAlbumDates(owner, until, until.plusMonths(1), 0)
                    .first(),
            )
            fixture.foundation.runs.forEach { account.db.runDao().upsertAggregate(it.toAggregate()) }
            assertEquals(
                2,
                account.db
                    .recordsDao()
                    .observeAlbumRuns(owner, from, until, 0)
                    .first()
                    .size,
            )
        }

    @Test fun `ALBUM_EMPTY_MONTH has no completed days`() =
        runTest {
            account.db.seedRecords(RecordsScenarios.generate(RecordsScenario.ALBUM_EMPTY_MONTH))
            assertEquals(emptyList<LocalDate>(), dates())
            assertEquals(0, account.db.recordsDao().countAlbumDays(owner, from, until))
        }

    private suspend fun dates(page: Int = 0) =
        account.db
            .recordsDao()
            .observeAlbumDates(owner, from, until, page * 16)
            .first()

    private fun LocalDate.unaryMinusForTest() = -toEpochDay()
}
