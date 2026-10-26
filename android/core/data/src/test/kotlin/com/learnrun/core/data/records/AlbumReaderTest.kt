package com.learnrun.core.data.records

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.learnrun.core.data.report.RecordCardRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.stage.ClockTicker
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.records.AlbumCardKind
import com.learnrun.core.fixtures.records.RecordsScenario
import com.learnrun.core.fixtures.records.RecordsScenarios
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.YearMonth
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AlbumReaderTest {
    private lateinit var account: TestAccount
    private val month = YearMonth.of(2026, 10)

    @Before fun setUp() {
        account = TestAccount.open(RecordsScenarios.OWNER)
    }

    @After fun tearDown() = account.close()

    private fun reader(): AlbumReader {
        val clock = RecordsScenarios.clock()
        return AlbumReader(
            account.databases,
            RecordCardRepositoryImpl(account.databases),
            clock,
            ClockTicker(ApplicationProvider.getApplicationContext<Context>(), clock),
        )
    }

    @Test fun `ALBUM_KIND TODAY read actual 009 cards and react to a later photo without run changes`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.ALBUM_KIND)
            account.db.seedRecords(fixture)
            val cards = RecordCardRepositoryImpl(account.databases)
            fixture.cards.forEach { assertTrue(cards.save(it) is DomainResult.Success) }
            val first = reader().page(month, 0).filter { it.totalDays == 3 }.first()
            assertEquals(listOf(AlbumCardKind.NONE, AlbumCardKind.AUTO, AlbumCardKind.PHOTO), first.cells.map { it.cardKind })
            assertEquals(listOf(true, false, false), first.cells.map { it.isToday })
            val auto = fixture.cards.first { it.runId == first.cells[1].runIds.single() }
            val photoId = Id(UUID.randomUUID())
            reader().page(month, 0).filter { it.cells.getOrNull(1)?.cardKind == AlbumCardKind.PHOTO }.test {
                expectNoEvents()
                assertTrue(
                    cards.save(
                        auto.copy(
                            id = photoId,
                            kind = com.learnrun.core.domain.report.card.CardKind.PHOTO,
                            imagePath = "cards/$photoId.png",
                        ),
                    ) is DomainResult.Success,
                )
                assertEquals(AlbumCardKind.PHOTO, awaitItem().cells[1].cardKind)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test fun `ALBUM_17 keeps both ordered runs in one cell and observes months`() =
        runTest {
            account.db.seedRecords(RecordsScenarios.generate(RecordsScenario.ALBUM_17))
            val reader = reader()
            assertEquals(listOf(month, month.minusMonths(1)), reader.months().filter { it.isNotEmpty() }.first())
            val first = reader.page(month, 0).filter { it.totalDays == 17 }.first()
            val last = reader.page(month, 1).filter { it.totalDays == 17 }.first()
            assertEquals(16, first.cells.size)
            assertEquals(1, last.cells.size)
            assertEquals(17, (first.cells + last.cells).map { it.localDate }.toSet().size)
            assertEquals(
                2,
                first.cells
                    .single { it.localDate.dayOfMonth == 21 }
                    .runIds.size,
            )
        }

    @Test fun `account switch cancels previous album and clears dates and cards`() =
        runTest {
            account.db.seedRecords(RecordsScenarios.generate(RecordsScenario.ALBUM_8))
            reader().page(month, 0).filter { it.totalDays == 8 }.first()
            reader().page(month, 0).test {
                while (awaitItem().totalDays != 8) { /* wait for Room */ }
                account.databases.open(Id(UUID.randomUUID()))
                assertEquals(emptyList<com.learnrun.core.domain.records.AlbumDayCell>(), awaitItem().cells)
                cancelAndIgnoreRemainingEvents()
            }
        }
}
