package com.learnrun.app.engagement

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.learnrun.app.di.EngagementRecordsModule
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.engagement.DefaultXpRepository
import com.learnrun.core.data.engagement.XpAwardDto
import com.learnrun.core.data.engagement.XpAwardStore
import com.learnrun.core.data.engagement.XpLineDto
import com.learnrun.core.data.records.RecordsReadRepositoryImpl
import com.learnrun.core.domain.engagement.XpAwardDraft
import com.learnrun.core.domain.engagement.XpLine
import com.learnrun.core.domain.engagement.XpReason
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.records.RecordDetail
import com.learnrun.core.domain.records.RecordXpEntry
import com.learnrun.core.domain.records.RecordXpReason
import com.learnrun.core.fixtures.records.FakeRecordsFeedbackRepository
import com.learnrun.core.fixtures.records.RecordsScenario
import com.learnrun.core.fixtures.records.RecordsScenarios
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Optional
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class EngagementRecordsXpIntegrationTest {
    @Test
    fun `stored award supplementation reaches record detail without changing the run`() =
        runBlocking {
            val fixture = RecordsScenarios.generate(RecordsScenario.DETAIL_EQUALS)
            val run = fixture.foundation.runs.last { it.kind.isStageRun }
            val databases = databases()
            try {
                val db = databases.open(run.userId)
                val original = run.toAggregate()
                db.runDao().upsertAggregate(original)
                val reader = EngagementRecordsModule.recordXpReader(DefaultXpRepository(databases))
                val records = RecordsReadRepositoryImpl(databases, FakeRecordsFeedbackRepository(), Optional.of(reader))
                val details = Channel<RecordDetail?>(Channel.UNLIMITED)
                val observer = launch(start = CoroutineStart.UNDISPATCHED) { records.observeDetail(run.id).collect { details.send(it) } }
                try {
                    suspend fun detailWhere(predicate: (RecordDetail) -> Boolean): RecordDetail =
                        withTimeout(5_000) {
                            var detail = details.receive()
                            while (detail == null || !predicate(detail)) detail = details.receive()
                            detail
                        }

                    assertFalse(detailWhere { !it.xpAvailable }.xpAvailable)
                    val store = XpAwardStore()
                    val draft =
                        XpAwardDraft(
                            run.id,
                            run.kind,
                            listOf(XpLine(XpReason.CHALLENGE_COMPLETE, 37)),
                            run.start.belongingWeek,
                            "saved-rule",
                        )
                    store.insertProvisional(db, run.userId, Id(UUID.randomUUID()), draft, RecordsScenarios.NOW)
                    assertEquals(
                        listOf(RecordXpEntry(RecordXpReason.CHALLENGE_COMPLETE, 37)),
                        detailWhere { it.xpAvailable }.xpEntries,
                    )
                    store.applyServer(
                        db,
                        run.userId,
                        XpAwardDto(
                            UUID.randomUUID(),
                            run.id.value,
                            run.kind.name,
                            listOf(XpLineDto("CHALLENGE_COMPLETE", 37), XpLineDto("CHALLENGE_PASS_BONUS", 19)),
                            56,
                            run.start.belongingWeek,
                            "saved-rule",
                            RecordsScenarios.NOW,
                            1,
                            RecordsScenarios.NOW,
                        ),
                    )
                    assertEquals(
                        listOf(
                            RecordXpEntry(RecordXpReason.CHALLENGE_COMPLETE, 37),
                            RecordXpEntry(RecordXpReason.CHALLENGE_PASS_BONUS, 19),
                        ),
                        detailWhere { it.xpEntries.size == 2 }.xpEntries,
                    )
                    assertNull(reader.observeRunEntries(Id(UUID.randomUUID())).first())
                    assertEquals(original, db.runDao().getAggregate(run.id.toString()))
                } finally {
                    observer.cancel()
                    observer.join()
                }
            } finally {
                databases.lock()
            }
        }

    @Test
    fun `active observation clears awards on account switch and logout`() =
        runBlocking {
            val run =
                RecordsScenarios
                    .generate(RecordsScenario.DETAIL_EQUALS)
                    .foundation.runs
                    .last { it.kind.isStageRun }
            val databases = databases()
            try {
                val db = databases.open(run.userId)
                db.runDao().upsertAggregate(run.toAggregate())
                XpAwardStore().insertProvisional(
                    db,
                    run.userId,
                    Id(UUID.randomUUID()),
                    XpAwardDraft(run.id, run.kind, listOf(XpLine(XpReason.CHALLENGE_COMPLETE, 37)), run.start.belongingWeek, "saved"),
                    RecordsScenarios.NOW,
                )
                val reader = EngagementRecordsModule.recordXpReader(DefaultXpRepository(databases))
                val values = Channel<List<RecordXpEntry>?>(Channel.UNLIMITED)
                val observer = launch(start = CoroutineStart.UNDISPATCHED) { reader.observeRunEntries(run.id).collect { values.send(it) } }
                try {
                    assertEquals(listOf(RecordXpEntry(RecordXpReason.CHALLENGE_COMPLETE, 37)), withTimeout(5_000) { values.receive() })
                    databases.open(Id(UUID.randomUUID()))
                    assertNull(withTimeout(5_000) { values.receive() })
                    // 같은 runId라도 새 계정에 저장된 적립 내역만 관찰한다.
                    val second = databases.currentUserId()!!
                    val secondDb = databases.require()
                    secondDb.runDao().upsertAggregate(run.copy(userId = second).toAggregate())
                    XpAwardStore().insertProvisional(
                        secondDb,
                        second,
                        Id(UUID.randomUUID()),
                        XpAwardDraft(run.id, run.kind, listOf(XpLine(XpReason.CHALLENGE_COMPLETE, 11)), run.start.belongingWeek, "saved"),
                        RecordsScenarios.NOW,
                    )
                    assertEquals(listOf(RecordXpEntry(RecordXpReason.CHALLENGE_COMPLETE, 11)), withTimeout(5_000) { values.receive() })
                    databases.lock()
                    assertNull(withTimeout(5_000) { values.receive() })
                    assertTrue(databases.currentUserId() == null)
                } finally {
                    observer.cancel()
                    observer.join()
                }
            } finally {
                databases.lock()
            }
        }

    private fun databases() =
        UserDatabaseProvider(ApplicationProvider.getApplicationContext()) { context, _ ->
            Room.inMemoryDatabaseBuilder(context, LearnRunDatabase::class.java).allowMainThreadQueries().build()
        }
}
