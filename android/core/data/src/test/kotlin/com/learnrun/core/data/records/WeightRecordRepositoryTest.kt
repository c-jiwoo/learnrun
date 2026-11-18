package com.learnrun.core.data.records

import android.database.sqlite.SQLiteConstraintException
import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.db.entity.run.RunAggregate
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.network.FoundationApi
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.data.sync.SessionRefresher
import com.learnrun.core.data.sync.SyncCoordinatorImpl
import com.learnrun.core.data.sync.SyncScheduler
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.port.SyncReason
import com.learnrun.core.domain.records.HcImportResult
import com.learnrun.core.domain.records.HealthConnectWeight
import com.learnrun.core.domain.records.LocalDateRange
import com.learnrun.core.domain.records.ManualWeightInput
import com.learnrun.core.domain.records.WeightEntryPoint
import com.learnrun.core.domain.records.WeightRecordSource
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response
import java.lang.reflect.Proxy
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WeightRecordRepositoryTest {
    private val seoul = ZoneId.of("Asia/Seoul")
    private val clock = FixedClock(Instant.parse("2026-10-23T12:00:00Z"), seoul)
    private val ids = SeededIdGenerator(1115)
    private lateinit var account: TestAccount
    private lateinit var repository: WeightRecordRepositoryImpl

    @Before
    fun setUp() {
        account = TestAccount.open()
        repository = WeightRecordRepositoryImpl(account.databases, OutboxWriter(ids), clock, ids)
    }

    @After
    fun tearDown() = account.close()

    @Test
    fun `WEIGHT_INPUT_RANGE rejects range precision and nonfinite without writes`() =
        runTest {
            for (value in listOf(29.9, 200.1, 70.25, 70.20000000001, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
                val result = repository.addManual(manual(value), WeightEntryPoint.RECORDS)
                assertTrue((result as DomainResult.Failure).error is DomainError.Validation)
            }
            assertTrue(repository.observeAll().first().isEmpty())
            assertTrue(account.outbox().isEmpty())
            assertNull(profileWeight())
            for (value in listOf(30.0, 70.2, 200.0)) {
                assertEquals(value, repository.addManual(manual(value), WeightEntryPoint.RECORDS).getOrNull()!!.weightKg, 0.0)
            }
        }

    @Test
    fun `WEIGHT_FUTURE both writers reject above five minutes without side effects and allow boundary and past`() =
        runTest {
            val future = clock.now().plusSeconds(300).plusNanos(1)
            val result = repository.addManual(ManualWeightInput(future, seoul, 70.2), WeightEntryPoint.RECORDS)
            assertEquals(DomainResult.Failure(DomainError.Validation("OUT_OF_RANGE", "measuredAt")), result)
            assertEquals(
                HcImportResult(0, 0, 1),
                repository.upsertFromHealthConnect(listOf(HealthConnectWeight("future", future, null, 71.123))).getOrNull(),
            )
            assertTrue(repository.observeAll().first().isEmpty())
            assertTrue(account.outbox().isEmpty())
            assertNull(profileWeight())
            for (at in listOf(clock.now().minusSeconds(86400), clock.now().plusSeconds(300))) {
                assertTrue(repository.addManual(ManualWeightInput(at, seoul, 70.2), WeightEntryPoint.RECORDS) is DomainResult.Success)
                assertEquals(
                    HcImportResult(1, 0, 0),
                    repository.upsertFromHealthConnect(listOf(HealthConnectWeight(at.toString(), at, null, 71.123))).getOrNull(),
                )
            }
            assertEquals(4, repository.observeAll().first().size)
            assertEquals(70.2, profileWeight()!!, 0.0)
        }

    @Test
    fun `WEIGHT_ENTRY accepts only four manual entrypoints and distinct originals`() =
        runTest {
            val manualEntries =
                listOf(WeightEntryPoint.ONBOARDING, WeightEntryPoint.GOAL_CHANGE, WeightEntryPoint.RECORDS, WeightEntryPoint.PROFILE)
            for (entry in manualEntries) {
                val saved = repository.addManual(manual(70.2), entry).getOrNull()!!
                assertEquals(entry, saved.entryPoint)
                assertEquals(WeightRecordSource.MANUAL, saved.source)
                assertNull(saved.externalRecordId)
                assertEquals(account.userId, saved.userId)
            }
            val before = account.outbox()
            val result = repository.addManual(manual(70.2), WeightEntryPoint.HEALTH_CONNECT)
            assertTrue((result as DomainResult.Failure).error is DomainError.Validation)
            assertEquals(before, account.outbox())
            val records = repository.observeAll().first()
            assertEquals(4, records.size)
            assertEquals(4, records.map { it.id }.toSet().size)
            assertEquals(1, before.count { it.kind == OutboxKind.PROFILE })
            assertEquals(4, before.count { it.kind == OutboxKind.WEIGHT })
        }

    @Test
    fun `HC_DUP preserves original metadata and counts mixed batch`() =
        runTest {
            val original = hc("one", 70.123)
            val batch =
                listOf(
                    original,
                    original.copy(weightKg = 80.0, zoneOffset = ZoneOffset.UTC),
                    hc("low", 29.9),
                    hc("high", 200.1),
                    hc("nan", Double.NaN),
                    hc("inf", Double.POSITIVE_INFINITY),
                )
            assertEquals(HcImportResult(1, 1, 4), repository.upsertFromHealthConnect(batch).getOrNull())
            val saved = repository.observeAll().first().single()
            assertEquals(70.123, saved.weightKg, 0.0)
            assertEquals(WeightEntryPoint.HEALTH_CONNECT, saved.entryPoint)
            assertEquals(ZoneOffset.ofHours(9), saved.zoneId)
            clock.moveTo(ZoneId.of("America/Los_Angeles"))
            assertEquals(HcImportResult(0, 1, 0), repository.upsertFromHealthConnect(listOf(original.copy(weightKg = 99.0))).getOrNull())
            assertEquals(saved, repository.observeAll().first().single())
            assertEquals(2, account.outbox().size)
            assertEquals(HcImportResult(0, 0, 0), repository.upsertFromHealthConnect(emptyList()).getOrNull())
        }

    @Test
    fun `HC_DUP concurrent imports remain one original and one weight mutation`() =
        runTest {
            val item = hc("one", 70.123)
            val results =
                listOf(
                    async {
                        repository.upsertFromHealthConnect(listOf(item)).getOrNull()!!
                    },
                    async { repository.upsertFromHealthConnect(listOf(item)).getOrNull()!! },
                ).awaitAll()
            assertEquals(1, results.sumOf { it.imported })
            assertEquals(1, results.sumOf { it.skippedDuplicate })
            assertEquals(1, repository.observeAll().first().size)
            assertEquals(1, account.outbox().count { it.kind == OutboxKind.WEIGHT })
        }

    @Test
    fun `HC_DUP database unique key prevents replacement and scopes duplicates to account`() =
        runTest {
            repository.upsertFromHealthConnect(listOf(hc("one", 70.123)))
            val original =
                account.db
                    .weightRecordDao()
                    .listAll(account.userId.toString())
                    .single()
            val duplicate = original.copy(id = UUID.randomUUID().toString(), weightKg = 90.0)
            assertThrows(SQLiteConstraintException::class.java) {
                kotlinx.coroutines.runBlocking { account.db.weightRecordDao().insert(duplicate) }
            }
            val foreign = duplicate.copy(userId = UUID.randomUUID().toString())
            account.db.weightRecordDao().insert(foreign)
            assertEquals(listOf(original.toDomain()), repository.observeAll().first())
            assertEquals(original.toDomain(), repository.observeLatest().first())
            assertEquals(70.123, profileWeight()!!, 0.0)
            assertEquals(listOf(foreign), account.db.weightRecordDao().listAll(foreign.userId))
        }

    @Test
    fun `WEIGHT_HISTORY preserves historical run snapshots calories and judgements`() =
        runTest {
            val fixture = RunFixtures.fullRun().toAggregate()
            account.db.runDao().upsertAggregate(fixture)
            val before = checkNotNull(account.db.runDao().getAggregate(fixture.run.id)).sortedRelations()
            assertTrue(repository.addManual(manual(70.2), WeightEntryPoint.RECORDS) is DomainResult.Success)
            assertEquals(HcImportResult(1, 0, 0), repository.upsertFromHealthConnect(listOf(hc("one", 72.123))).getOrNull())
            val after = checkNotNull(account.db.runDao().getAggregate(fixture.run.id)).sortedRelations()
            assertEquals(before, after)
        }

    @Test
    fun `WEIGHT_SAME_DAY latest manual wins over later HC using measurement time`() =
        runTest {
            repository.addManual(manual(70.5, "2026-10-22T08:00:00+09:00"), WeightEntryPoint.RECORDS)
            repository.upsertFromHealthConnect(listOf(hc("late", 70.1, "2026-10-22T21:00:00+09:00")))
            assertEquals(2, repository.observeAll().first().size)
            assertEquals(70.5, profileWeight()!!, 0.0)
            assertEquals(1, account.outbox().count { it.kind == OutboxKind.PROFILE })
            repository.addManual(manual(71.0, "2026-10-22T07:00:00+09:00"), WeightEntryPoint.RECORDS)
            assertEquals(70.5, profileWeight()!!, 0.0)
            repository.addManual(manual(70.2, "2026-10-22T09:00:00+09:00"), WeightEntryPoint.RECORDS)
            assertEquals(70.2, profileWeight()!!, 0.0)
            assertEquals(4, repository.observeAll().first().size)
        }

    @Test
    fun `WEIGHT_LATEST uses newest stored localDate and past manual does not replace newer HC`() =
        runTest {
            repository.upsertFromHealthConnect(listOf(hc("new", 69.123, "2026-10-23T00:30:00+09:00")))
            repository.addManual(manual(72.0, "2026-10-22T08:00:00-07:00", ZoneId.of("America/Los_Angeles")), WeightEntryPoint.RECORDS)
            assertEquals(69.123, profileWeight()!!, 0.0)
            assertEquals(LocalDate.parse("2026-10-23"), repository.observeLatest().first()!!.localDate)
            val daily = repository.observeDaily(LocalDateRange(LocalDate.parse("2026-10-22"), LocalDate.parse("2026-10-22"))).first()
            assertEquals(listOf(72.0), daily.map { it.weightKg })
            assertEquals(1, account.outbox().count { it.kind == OutboxKind.PROFILE })
        }

    @Test
    fun `WEIGHT_ZONE stores manual zone and HC offset or import zone once`() =
        runTest {
            val manual = repository.addManual(manual(70.2, "2026-10-22T00:30:00+09:00"), WeightEntryPoint.RECORDS).getOrNull()!!
            repository.upsertFromHealthConnect(
                listOf(
                    hc("offset", 71.0, "2026-10-21T23:30:00-07:00").copy(zoneOffset = ZoneOffset.ofHours(-7)),
                    hc("no-offset", 72.0).copy(zoneOffset = null),
                ),
            )
            val before = repository.observeAll().first()
            clock.moveTo(ZoneOffset.UTC)
            assertEquals(before, repository.observeAll().first())
            assertEquals(seoul, manual.zoneId)
            assertEquals(LocalDate.parse("2026-10-22"), manual.localDate)
            assertEquals(ZoneOffset.ofHours(-7), before.single { it.externalRecordId == "offset" }.zoneId)
            assertEquals(seoul, before.single { it.externalRecordId == "no-offset" }.zoneId)
        }

    @Test
    fun `WEIGHT_OUTBOX stores contract record and preserves existing profile metadata`() =
        runTest {
            val before =
                UserProfile
                    .initial(
                        account.userId,
                    ).copy(currentWeightKg = 80.0, weeklyReportNotificationReceive = false)
                    .toEntity(23, clock.now())
            account.db.userProfileDao().upsert(before)
            val saved = repository.addManual(manual(70.2), WeightEntryPoint.RECORDS).getOrNull()!!
            val profile = account.db.userProfileDao().get(account.userId.toString())!!
            assertEquals(before.copy(currentWeightKg = 70.2), profile)
            val weight = account.outbox().single { it.kind == OutboxKind.WEIGHT }
            val payload = Json.parseToJsonElement(weight.payload).jsonObject
            assertEquals(weight.mutationId, payload.getValue("mutationId").jsonPrimitive.content)
            val body = payload.getValue("record").jsonObject
            assertEquals(saved.id.toString(), body.getValue("id").jsonPrimitive.content)
            assertEquals(saved.localDate.toString(), body.getValue("localDate").jsonPrimitive.content)
            assertEquals(saved.zoneId.id, body.getValue("zoneId").jsonPrimitive.content)
            assertEquals(saved.measuredAt.toString(), body.getValue("measuredAt").jsonPrimitive.content)
            assertEquals("70.2", body.getValue("weightKg").jsonPrimitive.content)
            assertEquals(SyncState.PENDING, weight.state)
            assertEquals(account.userId.toString(), weight.userId)
            assertNotEquals(saved.id.toString(), weight.mutationId)
            assertEquals(SyncState.PENDING, saved.syncState)
            assertNull(saved.revision)
        }

    @Test
    fun `WEIGHT_NO_PATCH same profile value leaves profile and patch outbox untouched`() =
        runTest {
            val before = UserProfile.initial(account.userId).copy(currentWeightKg = 70.2).toEntity(4, clock.now())
            account.db.userProfileDao().upsert(before)
            repository.addManual(manual(70.2), WeightEntryPoint.RECORDS)
            assertEquals(before, account.db.userProfileDao().get(account.userId.toString()))
            assertEquals(listOf(OutboxKind.WEIGHT), account.outbox().map { it.kind })
        }

    @Test
    fun `WEIGHT_ROLLBACK all writes roll back at each persistence step`() =
        runTest {
            val before = UserProfile.initial(account.userId).copy(currentWeightKg = 80.0).toEntity(4, clock.now())
            account.db.userProfileDao().upsert(before)
            val failures =
                listOf(
                    Triple("weight_records", "INSERT", null),
                    Triple("outbox", "INSERT", "NEW.kind = 'WEIGHT'"),
                    Triple("user_profiles", "UPDATE", null),
                    Triple("outbox", "INSERT", "NEW.kind = 'PROFILE'"),
                )
            for ((table, event, condition) in failures) {
                account.failOn(table, event, condition)
                try {
                    assertEquals(
                        DomainResult.Failure(DomainError.Unavailable()),
                        repository.addManual(manual(70.2), WeightEntryPoint.RECORDS),
                    )
                    assertTrue(repository.observeAll().first().isEmpty())
                    assertTrue(account.outbox().isEmpty())
                    assertEquals(before, account.db.userProfileDao().get(account.userId.toString()))
                } finally {
                    account.clearFailures(table, event)
                }
            }
        }

    @Test
    fun `WEIGHT_ROLLBACK HC batch failure rolls back earlier items profile and outbox`() =
        runTest {
            account.failOn("weight_records", condition = "NEW.external_record_id = 'second'")
            val result = repository.upsertFromHealthConnect(listOf(hc("first", 71.0), hc("second", 70.0)))
            assertEquals(DomainResult.Failure(DomainError.Unavailable()), result)
            assertTrue(repository.observeAll().first().isEmpty())
            assertTrue(account.outbox().isEmpty())
            assertNull(profileWeight())
        }

    @Test
    fun `WEIGHT_ACCOUNT isolates users and locked reads clear values`() =
        runTest {
            repository.addManual(manual(70.2), WeightEntryPoint.RECORDS)
            val other = Id(UUID.randomUUID())
            account.databases.open(other)
            assertTrue(repository.observeAll().first().isEmpty())
            assertNull(repository.observeLatest().first())
            repository.upsertFromHealthConnect(listOf(hc("one", 80.123)))
            assertEquals(
                other,
                repository
                    .observeAll()
                    .first()
                    .single()
                    .userId,
            )
            assertTrue(account.outbox().all { it.userId == other.toString() })
            account.databases.lock()
            assertTrue(repository.observeAll().first().isEmpty())
            assertNull(repository.observeLatest().first())
            assertEquals(DomainResult.Failure(DomainError.Unauthenticated), repository.addManual(manual(70.2), WeightEntryPoint.RECORDS))
            assertEquals(DomainResult.Failure(DomainError.Unauthenticated), repository.upsertFromHealthConnect(listOf(hc("two", 80.0))))
        }

    @Test
    fun `WEIGHT_SYNC holds weight pending while existing profile worker still runs`() =
        runTest {
            repository.addManual(manual(70.2), WeightEntryPoint.RECORDS)
            val before = account.outbox().single { it.kind == OutboxKind.WEIGHT }
            val calls = mutableListOf<String>()
            val api =
                Proxy.newProxyInstance(FoundationApi::class.java.classLoader, arrayOf(FoundationApi::class.java)) { _, method, _ ->
                    calls += method.name
                    Response.error<Any>(503, "{}".toResponseBody())
                } as FoundationApi
            val scheduler =
                object : SyncScheduler {
                    override fun enqueue(
                        userId: Id,
                        delay: Duration,
                    ) = Unit

                    override fun cancel(userId: Id) = Unit
                }
            val coordinator = SyncCoordinatorImpl(account.databases, api, SessionRefresher { false }, scheduler, clock, backgroundScope)
            coordinator.syncFor(account.userId, SyncReason.MANUAL)
            assertEquals(listOf("patchProfile"), calls)
            assertEquals(before, account.db.outboxDao().get(before.mutationId))
            assertEquals(SyncState.RETRY, account.outbox().single { it.kind == OutboxKind.PROFILE }.state)
        }

    // Room @Relation의 반환 순서와 관계없이 모든 원본 열·관계 행이 그대로인지 비교한다.
    private fun RunAggregate.sortedRelations(): RunAggregate =
        copy(
            routePoints = routePoints.sortedBy { it.seq },
            splits = splits.sortedWith(compareBy({ it.kind }, { it.index })),
            cadenceSamples = cadenceSamples.sortedBy { it.seq },
            heartRateSamples = heartRateSamples.sortedBy { it.seq },
            pauses = pauses.sortedBy { it.position },
            weather = weather.sortedBy { it.position },
            segments = segments.sortedBy { it.seq },
            signals = signals.sortedBy { it.position },
            voiceLogs = voiceLogs.sortedBy { it.position },
        )

    private suspend fun profileWeight() =
        account.db
            .userProfileDao()
            .get(account.databases.currentUserId().toString())
            ?.currentWeightKg

    private fun manual(
        weight: Double,
        at: String = "2026-10-22T08:00:00+09:00",
        zone: ZoneId = seoul,
    ) = ManualWeightInput(
        java.time.OffsetDateTime
            .parse(at)
            .toInstant(),
        zone,
        weight,
    )

    private fun hc(
        id: String,
        weight: Double,
        at: String = "2026-10-22T08:00:00+09:00",
    ) = HealthConnectWeight(
        id,
        java.time.OffsetDateTime
            .parse(at)
            .toInstant(),
        ZoneOffset.ofHours(9),
        weight,
    )
}
