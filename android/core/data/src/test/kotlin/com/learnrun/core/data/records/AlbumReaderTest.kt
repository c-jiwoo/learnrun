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
import com.learnrun.core.domain.report.card.CardPhotoFiles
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
            val first = reader().month(month).filter { it.runDays == 3 }.first()
            assertEquals(listOf(AlbumCardKind.NONE, AlbumCardKind.AUTO, AlbumCardKind.PHOTO), first.cells.map { it.cardKind })
            assertEquals(listOf(true, false, false), first.cells.map { it.isToday })
            // 칸 그림: 사진 칸은 그 사진 카드 id의 사진만 담은 이미지 경로, 나머지는 null(섬).
            val photoCard = fixture.cards.first { it.runId == first.cells[2].runIds.single() }
            assertEquals(listOf(null, null, CardPhotoFiles.pathFor(photoCard.id)), first.cells.map { it.photoPath })
            assertEquals(1, first.photoCards)
            val auto = fixture.cards.first { it.runId == first.cells[1].runIds.single() }
            val photoId = Id(UUID.randomUUID())
            reader().month(month).filter { it.cells.getOrNull(1)?.cardKind == AlbumCardKind.PHOTO }.test {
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
                val updated = awaitItem()
                assertEquals(AlbumCardKind.PHOTO, updated.cells[1].cardKind)
                assertEquals(CardPhotoFiles.pathFor(photoId), updated.cells[1].photoPath)
                assertEquals(2, updated.photoCards)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test fun `ALBUM_17 reads all days in one month with both ordered runs in one cell and observes months`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.ALBUM_17)
            account.db.seedRecords(fixture)
            val reader = reader()
            assertEquals(listOf(month, month.minusMonths(1)), reader.months().filter { it.isNotEmpty() }.first())
            val album = reader.month(month).filter { it.runDays == 17 }.first()
            assertEquals(
                17,
                album.cells
                    .map { it.localDate }
                    .toSet()
                    .size,
            )
            assertEquals(album.cells.sortedByDescending { it.localDate }, album.cells)
            val twice = album.cells.single { it.localDate.dayOfMonth == 21 }
            assertEquals(2, twice.runIds.size)
            // 거리 합은 그날 run 거리 합, 월 총 거리는 칸 합이다.
            val october = fixture.foundation.runs.filter { it.start.localDate.monthValue == 10 }
            assertEquals(october.sumOf { it.tracking.distanceMeters }, album.totalDistanceMeters, 0.001)
        }

    @Test fun `account switch cancels previous album and clears dates and cards`() =
        runTest {
            account.db.seedRecords(RecordsScenarios.generate(RecordsScenario.ALBUM_8))
            reader().month(month).filter { it.runDays == 8 }.first()
            reader().month(month).test {
                while (awaitItem().runDays != 8) { /* wait for Room */ }
                account.databases.open(Id(UUID.randomUUID()))
                assertEquals(emptyList<com.learnrun.core.domain.records.AlbumDayCell>(), awaitItem().cells)
                cancelAndIgnoreRemainingEvents()
            }
        }
}
