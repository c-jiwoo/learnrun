package com.learnrun.core.data.records

import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.db.entity.SyncCursorEntity
import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.BatchItemResultDto
import com.learnrun.core.data.network.dto.BatchResultDto
import com.learnrun.core.data.network.dto.ErrorBodyDto
import com.learnrun.core.data.network.dto.ErrorDto
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.data.sync.SyncScheduler
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.records.HealthConnectWeight
import com.learnrun.core.domain.records.ManualWeightInput
import com.learnrun.core.domain.records.WeightEntryPoint
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.records.RecordsScenarios
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response
import java.io.IOException
import java.time.Duration
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WeightSyncTest {
    private lateinit var account: TestAccount
    private val clock = RecordsScenarios.clock()
    private val ids = SeededIdGenerator(75075)
    private val delays = mutableListOf<Duration>()
    private val scheduler =
        object : SyncScheduler {
            override fun enqueue(
                userId: Id,
                delay: Duration,
            ) {
                delays += delay
            }

            override fun cancel(userId: Id) = Unit
        }
    private lateinit var repository: WeightRecordRepositoryImpl

    @Before fun setUp() {
        account = TestAccount.open(RecordsScenarios.OWNER)
        repository = WeightRecordRepositoryImpl(account.databases, OutboxWriter(ids), clock, ids, scheduler)
    }

    @After fun tearDown() = account.close()

    private fun sync(api: WeightApi) =
        WeightRecordsSync(account.databases, api, clock, scheduler, WeightCurrentProfileUpdater(OutboxWriter(ids)))

    private suspend fun manual(kg: Double = 70.2) =
        repository.addManual(ManualWeightInput(clock.now(), clock.zoneId(), kg), WeightEntryPoint.RECORDS).getOrNull()!!

    private suspend fun queued() = account.outbox().filter { it.kind == OutboxKind.WEIGHT }

    private fun dto(row: WeightRecordEntity) =
        WeightDto(
            UUID.fromString(row.id),
            row.measuredAt,
            row.zoneId.id,
            row.localDate,
            row.weightKg,
            row.source,
            checkNotNull(row.entryPoint),
            row.externalRecordId,
            account.userId.value,
            clock.now(),
            1,
            clock.now(),
        )

    private fun json(
        body: String,
        code: Int = 200,
    ) = MockResponse
        .Builder()
        .code(code)
        .addHeader("Content-Type", "application/json")
        .body(body)
        .build()

    private fun page(
        rows: List<WeightDto>,
        cursor: String = "1",
    ) = NetworkJson.json.encodeToString(WeightPageDto.serializer(), WeightPageDto(rows, cursor, false))

    private fun ack(
        row: com.learnrun.core.data.db.entity.OutboxEntity,
        canonical: UUID,
        status: String = "APPLIED",
    ) = NetworkJson.json.encodeToString(
        BatchResultDto.serializer(),
        BatchResultDto(
            listOf(
                BatchItemResultDto(
                    UUID.fromString(row.mutationId),
                    canonical,
                    status,
                    if (status in setOf("APPLIED", "DUPLICATE")) 1 else null,
                    null,
                    if (status in setOf("APPLIED", "DUPLICATE")) clock.now() else null,
                    if (status == "REJECTED") ErrorDto(ErrorBodyDto("VALIDATION_FAILED", "Check weight", "test")) else null,
                ),
            ),
        ),
    )

    @Test fun `WEIGHT_SYNC sends preexisting outbox exact contract and idempotent HC canonical older than cursor`() =
        runTest {
            repository.upsertFromHealthConnect(listOf(HealthConnectWeight("hc-one", clock.now(), null, 70.123)))
            val pending = queued().single()
            val original =
                account.db
                    .weightRecordDao()
                    .listAll(account.userId.toString())
                    .single()
            val canonical = dto(original).copy(id = UUID.randomUUID(), weightKg = 71.123, revision = 2)
            account.db.syncCursorDao().upsert(SyncCursorEntity(account.userId.toString(), "weights", "old-high-cursor", null))
            MockWebServer().use { server ->
                server.start()
                server.enqueue(json(ack(pending, canonical.id, "DUPLICATE")))
                server.enqueue(json(page(listOf(canonical))))
                val delegate = sync(WeightApi.create(server.url("/api/v1/").toString(), OkHttpClient()))
                delegate.run(account.db, account.userId)
                val request = server.takeRequest()
                assertEquals("/api/v1/me/weights:sync", request.url.encodedPath)
                val payload = NetworkJson.json.parseToJsonElement(checkNotNull(request.body).utf8()).jsonObject
                assertEquals("1.0.0", payload.getValue("contractVersion").jsonPrimitive.content)
                val sent =
                    payload
                        .getValue("items")
                        .jsonArray
                        .single()
                        .jsonObject
                assertEquals(NetworkJson.json.parseToJsonElement(pending.payload), sent)
                assertEquals("/api/v1/me/weights", server.takeRequest().url.encodedPath)
                val saved =
                    account.db
                        .weightRecordDao()
                        .listAll(account.userId.toString())
                        .single()
                assertEquals(canonical.id.toString(), saved.id)
                assertEquals(71.123, saved.weightKg, 0.0)
                assertEquals(SyncState.SYNCED, saved.syncState)
                assertTrue(queued().isEmpty())
                assertEquals(
                    71.123,
                    account.db
                        .userProfileDao()
                        .get(account.userId.toString())!!
                        .currentWeightKg!!,
                    0.0,
                )
                server.enqueue(json(page(emptyList(), "1")))
                delegate.run(account.db, account.userId)
                assertEquals("1", server.takeRequest().url.queryParameter("cursor"))
                assertEquals(
                    saved,
                    account.db
                        .weightRecordDao()
                        .listAll(account.userId.toString())
                        .single(),
                )
            }
        }

    @Test fun `WEIGHT_SYNC bounded rescan resumes after restart until late HC canonical is applied`() =
        runTest {
            repository.upsertFromHealthConnect(listOf(HealthConnectWeight("hc-late", clock.now(), null, 70.123)))
            val pending = queued().single()
            val owner = account.userId.toString()
            val original = account.db.weightRecordDao().get(owner, pending.entityId)!!
            val canonical = dto(original).copy(id = UUID.randomUUID(), weightKg = 71.123)
            account.db.syncCursorDao().upsert(SyncCursorEntity(owner, "weights", "previous-high", null))
            val requested = mutableListOf<String?>()
            var pushes = 0
            val api =
                object : WeightApi {
                    override suspend fun sync(body: WeightBatchDto): Response<BatchResultDto> {
                        assertEquals(
                            NetworkJson.json.decodeFromString(WeightMutationDto.serializer(), pending.payload),
                            body.items.single(),
                        )
                        pushes++
                        return Response.success(
                            NetworkJson.json.decodeFromString(BatchResultDto.serializer(), ack(pending, canonical.id, "DUPLICATE")),
                        )
                    }

                    override suspend fun list(
                        cursor: String?,
                        limit: Int,
                    ): Response<WeightPageDto> {
                        requested += cursor
                        val offset = cursor?.toInt() ?: 0
                        val rows =
                            if (offset < 10_000) {
                                (offset until offset + 100).map { index ->
                                    canonical.copy(id = UUID.randomUUID(), externalRecordId = "history-$index")
                                }
                            } else {
                                listOf(canonical)
                            }
                        return Response.success(WeightPageDto(rows, (offset + rows.size).toString(), offset < 10_000))
                    }
                }
            sync(api).run(account.db, account.userId)
            assertEquals(pending, queued().single())
            assertEquals(original, account.db.weightRecordDao().get(owner, original.id))
            val savedCursor =
                account.db
                    .syncCursorDao()
                    .get(owner, "weights")!!
                    .cursor
            val firstPassRequests = requested.size

            sync(api).run(account.db, account.userId)
            assertEquals(savedCursor, requested[firstPassRequests])
            assertEquals(2, pushes)
            assertTrue(queued().isEmpty())
            assertNull(account.db.weightRecordDao().get(owner, original.id))
            val saved = account.db.weightRecordDao().get(owner, canonical.id.toString())!!
            assertEquals(canonical, dto(saved))
            assertEquals(SyncState.SYNCED, saved.syncState)
            assertNull(account.db.syncCursorDao().get(owner, "weights_rescan"))
            assertEquals(
                10_001,
                account.db
                    .weightRecordDao()
                    .listAll(owner)
                    .size,
            )
        }

    @Test fun `WEIGHT_SYNC interrupted rescan preserves progress and terminal failure rolls back canonical and marker`() =
        runTest {
            repository.upsertFromHealthConnect(listOf(HealthConnectWeight("hc-interrupted", clock.now(), null, 70.123)))
            val pending = queued().single()
            val owner = account.userId.toString()
            val original = account.db.weightRecordDao().get(owner, pending.entityId)!!
            val canonical = dto(original).copy(id = UUID.randomUUID(), weightKg = 71.123)
            val history =
                (0 until 100).map { index ->
                    canonical.copy(id = UUID.randomUUID(), externalRecordId = "history-$index")
                }
            val requested = mutableListOf<String?>()
            var interrupted = false
            val api =
                object : WeightApi {
                    override suspend fun sync(body: WeightBatchDto): Response<BatchResultDto> {
                        assertEquals(
                            NetworkJson.json.decodeFromString(WeightMutationDto.serializer(), pending.payload),
                            body.items.single(),
                        )
                        return Response.success(
                            NetworkJson.json.decodeFromString(BatchResultDto.serializer(), ack(pending, canonical.id, "DUPLICATE")),
                        )
                    }

                    override suspend fun list(
                        cursor: String?,
                        limit: Int,
                    ): Response<WeightPageDto> {
                        requested += cursor
                        if (cursor == null) return Response.success(WeightPageDto(history, "resume", true))
                        if (!interrupted) {
                            interrupted = true
                            throw IOException("connection lost")
                        }
                        return Response.success(WeightPageDto(listOf(canonical), "end", false))
                    }
                }
            sync(api).run(account.db, account.userId)
            assertEquals(
                "resume",
                account.db
                    .syncCursorDao()
                    .get(owner, "weights")!!
                    .cursor,
            )
            assertTrue(account.db.syncCursorDao().get(owner, "weights_rescan") != null)
            assertEquals(pending, queued().single())
            val beforeProfile = account.db.userProfileDao().get(owner)
            account.failOn("sync_cursors", "DELETE", "OLD.stream = 'weights_rescan'")
            sync(api).run(account.db, account.userId)
            assertEquals("resume", requested.last())
            assertEquals(
                "resume",
                account.db
                    .syncCursorDao()
                    .get(owner, "weights")!!
                    .cursor,
            )
            assertTrue(account.db.syncCursorDao().get(owner, "weights_rescan") != null)
            assertEquals(pending, queued().single())
            assertEquals(original, account.db.weightRecordDao().get(owner, original.id))
            assertNull(account.db.weightRecordDao().get(owner, canonical.id.toString()))
            assertEquals(beforeProfile, account.db.userProfileDao().get(owner))
            account.clearFailures("sync_cursors", "DELETE")

            sync(api).run(account.db, account.userId)
            assertEquals(listOf(null, "resume", "resume", "resume"), requested)
            assertTrue(queued().isEmpty())
            assertNull(account.db.weightRecordDao().get(owner, original.id))
            assertEquals(
                canonical.weightKg,
                account.db
                    .weightRecordDao()
                    .get(owner, canonical.id.toString())!!
                    .weightKg,
                0.0,
            )
            assertEquals(
                "end",
                account.db
                    .syncCursorDao()
                    .get(owner, "weights")!!
                    .cursor,
            )
            assertNull(account.db.syncCursorDao().get(owner, "weights_rescan"))
        }

    @Test fun `WEIGHT_SYNC partial rejection keeps original and sends remaining manual`() =
        runTest {
            val stored = manual()
            val legacy = account.db.weightRecordDao().get(account.userId.toString(), stored.id.toString())!!
            val pending = queued().single()
            account.db.outboxDao().delete(pending.mutationId)
            val future = legacy.copy(measuredAt = clock.now().plusSeconds(3600))
            account.db.weightRecordDao().update(future)
            account.db.enqueueWeight(future, Id(UUID.fromString(pending.mutationId)))
            manual(70.3)
            val rows = queued()
            val first = account.db.weightRecordDao().get(account.userId.toString(), rows[0].entityId)!!
            val second = account.db.weightRecordDao().get(account.userId.toString(), rows[1].entityId)!!
            MockWebServer().use { server ->
                server.start()
                server.enqueue(json(ack(rows[0], UUID.fromString(first.id), "REJECTED")))
                server.enqueue(json(ack(rows[1], UUID.fromString(second.id))))
                server.enqueue(json(page(listOf(dto(second)))))
                sync(WeightApi.create(server.url("/api/v1/").toString(), OkHttpClient())).run(account.db, account.userId)
                assertEquals(SyncState.CONFLICT, queued().single().state)
                assertEquals("VALIDATION_FAILED", queued().single().lastError)
                assertEquals(
                    first.weightKg,
                    account.db
                        .weightRecordDao()
                        .get(account.userId.toString(), first.id)!!
                        .weightKg,
                    0.0,
                )
                assertEquals(2, repository.observeAll().first().size)
                assertEquals(
                    SyncState.SYNCED,
                    account.db
                        .weightRecordDao()
                        .get(account.userId.toString(), second.id)!!
                        .syncState,
                )
            }
        }

    @Test fun `WEIGHT_SYNC invalid local payload preserves original and continues normal push and pull`() =
        runTest {
            manual()
            manual(70.3)
            val rows = queued()
            val broken = rows[0]
            val original = account.db.weightRecordDao().get(account.userId.toString(), broken.entityId)!!
            account.db.outboxDao().update(broken.copy(payload = "{invalid"))
            val valid = account.db.weightRecordDao().get(account.userId.toString(), rows[1].entityId)!!
            MockWebServer().use { server ->
                server.start()
                server.enqueue(json(ack(rows[1], UUID.fromString(valid.id))))
                server.enqueue(json(page(listOf(dto(valid)))))
                sync(WeightApi.create(server.url("/api/v1/").toString(), OkHttpClient())).run(account.db, account.userId)
                assertEquals(2, server.requestCount)
                val retained = queued().single()
                assertEquals("{invalid", retained.payload)
                assertEquals("INVALID_LOCAL_PAYLOAD", retained.lastError)
                assertEquals(SyncState.CONFLICT, retained.state)
                assertNull(retained.nextAttemptAt)
                assertEquals(
                    original.copy(syncState = SyncState.CONFLICT),
                    account.db.weightRecordDao().get(account.userId.toString(), original.id),
                )
                assertEquals(
                    SyncState.SYNCED,
                    account.db
                        .weightRecordDao()
                        .get(account.userId.toString(), valid.id)!!
                        .syncState,
                )
                assertEquals(
                    "1",
                    account.db
                        .syncCursorDao()
                        .get(account.userId.toString(), "weights")!!
                        .cursor,
                )
            }
        }

    @Test fun `WEIGHT_SYNC HTTP backoff retains pending and honors Retry-After`() =
        runTest {
            manual()
            MockWebServer().use { server ->
                server.start()
                server.enqueue(
                    MockResponse
                        .Builder()
                        .code(429)
                        .addHeader("Retry-After", "600")
                        .body("{}")
                        .build(),
                )
                val delegate = sync(WeightApi.create(server.url("/api/v1/").toString(), OkHttpClient()))
                delegate.run(account.db, account.userId)
                assertEquals(SyncState.RETRY, queued().single().state)
                assertTrue(Duration.between(clock.now(), queued().single().nextAttemptAt) >= Duration.ofSeconds(600))
                server.enqueue(json(page(emptyList())))
                delegate.run(account.db, account.userId)
                assertEquals(2, server.requestCount) // second pass pulls but does not resend before Retry-After
            }
        }

    @Test fun `WEIGHT_SYNC 410 restore preserves unsent local manual and page failure rolls back records cursor and profile`() =
        runTest {
            manual()
            val local =
                account.db
                    .weightRecordDao()
                    .listAll(account.userId.toString())
                    .single()
            val row = queued().single()
            account.db.outboxDao().updateState(row.mutationId, SyncState.RETRY, 1, clock.now().plusSeconds(600), "HTTP_429")
            account.db.syncCursorDao().upsert(SyncCursorEntity(account.userId.toString(), "weights", "expired", null))
            val remote = dto(local).copy(id = UUID.randomUUID(), weightKg = 69.2)
            val beforeProfile = account.db.userProfileDao().get(account.userId.toString())
            account.failOn("sync_cursors")
            MockWebServer().use { server ->
                server.start()
                server.enqueue(json("{}", 410))
                server.enqueue(json(page(listOf(remote))))
                val delegate = sync(WeightApi.create(server.url("/api/v1/").toString(), OkHttpClient()))
                delegate.run(account.db, account.userId)
                assertEquals(listOf(local), account.db.weightRecordDao().listAll(account.userId.toString()))
                assertEquals(beforeProfile, account.db.userProfileDao().get(account.userId.toString()))
                assertNull(account.db.syncCursorDao().get(account.userId.toString(), "weights"))
                account.clearFailures("sync_cursors")
                server.enqueue(json(page(listOf(remote))))
                delegate.run(account.db, account.userId)
                assertEquals(2, repository.observeAll().first().size)
                assertEquals(local, account.db.weightRecordDao().get(account.userId.toString(), local.id))
            }
        }

    @Test fun `WEIGHT_SYNC account change during response cannot apply rows or cursor to another account`() =
        runTest {
            manual()
            val old = account.db
            val other = Id(UUID.randomUUID())
            val api =
                object : WeightApi {
                    override suspend fun sync(body: WeightBatchDto): Response<BatchResultDto> {
                        account.databases.open(other)
                        val m = body.items.single()
                        return Response.success(
                            BatchResultDto(listOf(BatchItemResultDto(m.mutationId, m.record.id, "APPLIED", 1, null, clock.now(), null))),
                        )
                    }

                    override suspend fun list(
                        cursor: String?,
                        limit: Int,
                    ): Response<WeightPageDto> = error("must stop on account switch")
                }
            sync(api).run(old, RecordsScenarios.OWNER)
            assertTrue(repository.observeAll().first().isEmpty())
            assertTrue(account.outbox().isEmpty())
            assertNull(account.db.syncCursorDao().get(other.toString(), "weights"))
        }

    @Test fun `WEIGHT_SYNC auth refresh cannot resend previous account body with another token`() =
        runTest {
            manual()
            val mutation = NetworkJson.json.decodeFromString(WeightMutationDto.serializer(), queued().single().payload)
            var session = account.userId to "original-access"
            MockWebServer().use { server ->
                server.start()
                server.enqueue(json("{}", 401))
                val client =
                    OkHttpClient
                        .Builder()
                        .addInterceptor { chain ->
                            chain.proceed(
                                chain
                                    .request()
                                    .newBuilder()
                                    .header("Authorization", "Bearer ${session.second}")
                                    .build(),
                            )
                        }.authenticator { _, response ->
                            session = Id(UUID.randomUUID()) to "other-access"
                            response.request
                                .newBuilder()
                                .header("Authorization", "Bearer ${session.second}")
                                .build()
                        }.build()
                val api = WeightApi.create(server.url("/api/v1/").toString(), client) { session }
                val bound = (api as AccountScopedWeightApi).forAccount(account.userId)
                try {
                    bound.sync(WeightBatchDto(listOf(mutation)))
                    throw AssertionError("must stop before second account request")
                } catch (_: IOException) {
                    assertEquals(1, server.requestCount)
                    assertEquals("Bearer original-access", server.takeRequest().headers["Authorization"])
                    assertEquals(1, queued().size)
                }
            }
        }

    @Test fun `WEIGHT_SYNC producer schedules only committed manual and imported HC with positive followup`() =
        runTest {
            manual()
            assertEquals(listOf(Duration.ofSeconds(1)), delays)
            delays.clear()
            val hc = HealthConnectWeight("hc", clock.now(), null, 70.123)
            repository.upsertFromHealthConnect(listOf(hc))
            assertEquals(listOf(Duration.ofSeconds(1)), delays)
            delays.clear()
            repository.upsertFromHealthConnect(listOf(hc))
            repository.upsertFromHealthConnect(emptyList())
            repository.addManual(ManualWeightInput(clock.now(), clock.zoneId(), 70.25), WeightEntryPoint.RECORDS)
            repository.addManual(ManualWeightInput(clock.now().plusSeconds(301), clock.zoneId(), 70.4), WeightEntryPoint.RECORDS)
            repository.upsertFromHealthConnect(listOf(hc.copy(externalRecordId = "future", measuredAt = clock.now().plusSeconds(301))))
            account.failOn("outbox")
            repository.addManual(ManualWeightInput(clock.now(), clock.zoneId(), 70.4), WeightEntryPoint.RECORDS)
            assertTrue(delays.isEmpty())
        }

    @Test fun `WEIGHT_SYNC IOException retries while unrelated milestone step still runs`() =
        runTest {
            manual()
            val failing =
                object : WeightApi {
                    override suspend fun sync(body: WeightBatchDto): Response<BatchResultDto> = throw IOException("offline")

                    override suspend fun list(
                        cursor: String?,
                        limit: Int,
                    ): Response<WeightPageDto> = error("push failed")
                }
            var milestoneReads = 0
            val milestones =
                object : MilestoneApi {
                    override suspend fun sync(body: MilestoneBatchDto): Response<BatchResultDto> = error("no milestones")

                    override suspend fun list(
                        cursor: String?,
                        limit: Int,
                    ): Response<MilestonePageDto> {
                        milestoneReads++
                        return Response.success(MilestonePageDto(emptyList(), "0", false))
                    }
                }
            RecordsSyncAdapter(account.databases, milestones, clock, scheduler, sync(failing)).run(account.db, account.userId)
            assertEquals(1, milestoneReads)
            assertEquals(SyncState.RETRY, queued().single().state)
            assertEquals(1, queued().single().attempts)
        }
}
