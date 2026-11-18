package com.learnrun.core.data.records

import com.learnrun.core.data.db.entity.SyncCursorEntity
import com.learnrun.core.data.db.entity.run.RunCompletionOriginEntity
import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.BatchItemResultDto
import com.learnrun.core.data.network.dto.BatchResultDto
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.SyncScheduler
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.port.CompletionOrigin
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.records.RecordsScenario
import com.learnrun.core.fixtures.records.RecordsScenarios
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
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
class RecordsSyncAdapterTest {
    private lateinit var account: TestAccount
    private val clock = RecordsScenarios.clock()
    private val ids = SeededIdGenerator(61051)
    private lateinit var repository: DistanceMilestoneRepositoryImpl
    private val scheduled = mutableListOf<Id>()
    private val delays = mutableListOf<Duration>()
    private val scheduler =
        object : SyncScheduler {
            override fun enqueue(
                userId: Id,
                delay: Duration,
            ) {
                scheduled += userId
                delays += delay
            }

            override fun cancel(userId: Id) = Unit
        }

    @Before fun setUp() {
        account = TestAccount.open(RecordsScenarios.OWNER)
        repository = DistanceMilestoneRepositoryImpl(account.databases, clock, ids)
    }

    @After fun tearDown() = account.close()

    private suspend fun seed(): DistanceMilestoneEntity {
        val fixture = RecordsScenarios.generate(RecordsScenario.MILESTONE_ONCE)
        account.db.seedRecords(fixture)
        val run = fixture.foundation.runs.last()
        account.db.runCompletionOriginDao().insertIfAbsent(RunCompletionOriginEntity(run.id.toString(), CompletionOrigin.LOCAL_FINISH))
        MilestoneOnRunCompleted(
            account.databases,
            clock,
            ids,
        ).apply(account.databases.current.value!!, run.id.toString(), CompletionOrigin.LOCAL_FINISH)
        return account.db.distanceMilestoneDao().get(account.userId.toString(), "MARIANA_TRENCH")!!
    }

    @Test fun `API_MILESTONE_RACE canonical older row and first celebration reconcile through real wire`() =
        runTest {
            val local = seed()
            repository.markCelebrated(Id(UUID.fromString(local.runId)), local.targetKey)
            account.db.syncCursorDao().upsert(
                SyncCursorEntity(account.userId.toString(), RecordsSyncAdapter.STREAM, "already-past-canonical", null),
            )
            val queued = account.outbox()
            val canonicalId = UUID.randomUUID()
            val firstAt = clock.now().minusSeconds(600)
            val canonicalRun =
                RecordsScenarios
                    .generate(RecordsScenario.MILESTONE_ONCE)
                    .foundation.runs
                    .first()
                    .id.value
            val canonical =
                local.dto().copy(
                    id = canonicalId,
                    runId = canonicalRun,
                    cumulativeBeforeMeters = 3_000.0,
                    cumulativeAfterMeters = 13_000.0,
                    celebratedAt = firstAt,
                    revision = 3,
                )
            MockWebServer().use { server ->
                server.start()
                for (row in queued) {
                    val ack =
                        BatchResultDto(
                            listOf(
                                BatchItemResultDto(UUID.fromString(row.mutationId), canonicalId, "DUPLICATE", 3, null, clock.now(), null),
                            ),
                        )
                    server.enqueue(json(NetworkJson.json.encodeToString(BatchResultDto.serializer(), ack)))
                }
                server.enqueue(
                    json(NetworkJson.json.encodeToString(MilestonePageDto.serializer(), MilestonePageDto(listOf(canonical), "3", false))),
                )
                val adapter =
                    RecordsSyncAdapter(
                        account.databases,
                        MilestoneApi.create(server.url("/api/v1/").toString(), OkHttpClient()),
                        clock,
                        scheduler,
                    )
                adapter.run(account.db, account.userId)
                val create = server.takeRequest()
                assertEquals("/api/v1/me/distance-milestones:sync", create.url.encodedPath)
                val body = NetworkJson.json.parseToJsonElement(create.body!!.utf8()).jsonObject
                assertEquals("1.0.0", body.getValue("contractVersion").jsonPrimitive.content)
                val item =
                    body
                        .getValue("items")
                        .jsonArray
                        .single()
                        .jsonObject
                assertEquals("CREATE", item.getValue("action").jsonPrimitive.content)
                assertEquals(setOf("mutationId", "action", "create"), item.keys)
                assertEquals(
                    local.runId,
                    item
                        .getValue("create")
                        .jsonObject
                        .getValue("runId")
                        .jsonPrimitive.content,
                )
                val mark =
                    NetworkJson.json
                        .parseToJsonElement(
                            server.takeRequest().body!!.utf8(),
                        ).jsonObject
                        .getValue("items")
                        .jsonArray
                        .single()
                        .jsonObject
                assertEquals(setOf("mutationId", "action", "targetKey", "celebratedAt"), mark.keys)
                assertEquals("MARK_CELEBRATED", mark.getValue("action").jsonPrimitive.content)
                val pull = server.takeRequest()
                assertEquals("/api/v1/me/distance-milestones", pull.url.encodedPath)
                assertEquals("100", pull.url.queryParameter("limit"))
                assertNull(pull.url.queryParameter("cursor"))
                val stored = account.db.distanceMilestoneDao().get(local.userId, local.targetKey)!!
                assertEquals(canonicalId.toString(), stored.id)
                assertEquals(canonicalRun.toString(), stored.runId)
                assertEquals(firstAt, stored.celebratedAt)
                assertEquals(canonical.cumulativeBeforeMeters, stored.cumulativeBeforeMeters, 0.0)
                assertTrue(account.outbox().isEmpty())
            }
        }

    @Test fun `API_RESTORE expired cursor full pages preserve unsent local creation and never evaluate milestones`() =
        runTest {
            val local = seed()
            val before = account.outbox()
            account.db.syncCursorDao().upsert(SyncCursorEntity(account.userId.toString(), RecordsSyncAdapter.STREAM, "expired", null))
            val cursors = mutableListOf<String?>()
            val api =
                object : MilestoneApi {
                    override suspend fun sync(body: MilestoneBatchDto): Response<BatchResultDto> = throw IOException("offline")

                    override suspend fun list(
                        cursor: String?,
                        limit: Int,
                    ): Response<MilestonePageDto> = error("push must retry first")
                }
            RecordsSyncAdapter(account.databases, api, clock, scheduler).run(account.db, account.userId)
            assertEquals(before, account.outbox())
            assertEquals(local, account.db.distanceMilestoneDao().get(local.userId, local.targetKey))
            assertTrue(scheduled.isNotEmpty())
            // 수신 전용 실행: 기존 로컬 행은 삭제하지 않고 서버 cursor만 처음부터 받는다.
            account.db.outboxDao().delete(before.single().mutationId)
            MockWebServer().use { server ->
                server.start()
                server.enqueue(MockResponse.Builder().code(410).build())
                server.enqueue(
                    json(NetworkJson.json.encodeToString(MilestonePageDto.serializer(), MilestonePageDto(emptyList(), "1", true))),
                )
                server.enqueue(
                    json(NetworkJson.json.encodeToString(MilestonePageDto.serializer(), MilestonePageDto(emptyList(), "2", false))),
                )
                RecordsSyncAdapter(
                    account.databases,
                    MilestoneApi.create(server.url("/").toString(), OkHttpClient()),
                    clock,
                    scheduler,
                ).run(account.db, account.userId)
                repeat(3) { cursors += server.takeRequest().url.queryParameter("cursor") }
            }
            assertEquals(listOf("expired", null, "1"), cursors)
            assertEquals(local, account.db.distanceMilestoneDao().get(local.userId, local.targetKey))
            assertEquals(
                "2",
                account.db
                    .syncCursorDao()
                    .get(local.userId, RecordsSyncAdapter.STREAM)!!
                    .cursor,
            )
            assertTrue(account.outbox().isEmpty())
        }

    @Test fun `API_RESTORE page and cursor roll back together on failed cursor write`() =
        runTest {
            val local = seed()
            account.db.outboxDao().delete(account.outbox().single().mutationId)
            account.db.distanceMilestoneDao().delete(local.id)
            account.failOn("sync_cursors")
            val api =
                object : MilestoneApi {
                    override suspend fun sync(body: MilestoneBatchDto): Response<BatchResultDto> = error("no push")

                    override suspend fun list(
                        cursor: String?,
                        limit: Int,
                    ): Response<MilestonePageDto> = Response.success(MilestonePageDto(listOf(local.dto()), "new", false))
                }
            val adapter = RecordsSyncAdapter(account.databases, api, clock, scheduler)
            adapter.run(account.db, account.userId)
            assertNull(account.db.distanceMilestoneDao().get(local.userId, local.targetKey))
            assertNull(account.db.syncCursorDao().get(local.userId, RecordsSyncAdapter.STREAM))
            account.clearFailures("sync_cursors")
            adapter.run(account.db, account.userId)
            assertEquals(
                local.id,
                account.db
                    .distanceMilestoneDao()
                    .get(local.userId, local.targetKey)!!
                    .id,
            )
            assertEquals(
                "new",
                account.db
                    .syncCursorDao()
                    .get(local.userId, RecordsSyncAdapter.STREAM)!!
                    .cursor,
            )
            assertTrue(account.outbox().isEmpty())
        }

    @Test fun `mutation added during pull schedules a separate coordinator pass before sending it`() =
        runTest {
            val local = seed()
            account.db.outboxDao().delete(account.outbox().single().mutationId)
            val api =
                object : MilestoneApi {
                    override suspend fun sync(body: MilestoneBatchDto): Response<BatchResultDto> =
                        error("next coordinator pass must sync runs first")

                    override suspend fun list(
                        cursor: String?,
                        limit: Int,
                    ): Response<MilestonePageDto> {
                        repository.markCelebrated(Id(UUID.fromString(local.runId)), local.targetKey)
                        return Response.success(MilestonePageDto(listOf(local.dto()), "new", false))
                    }
                }
            RecordsSyncAdapter(account.databases, api, clock, scheduler).run(account.db, account.userId)
            assertEquals(1, account.outbox().size)
            assertEquals(
                "MARK_CELEBRATED",
                NetworkJson.json.decodeFromString(MilestoneMutationDto.serializer(), account.outbox().single().payload).action,
            )
            assertTrue("follow-up must use the retry work name, not immediate KEEP", delays.any { !it.isZero })
        }

    @Test fun `ACCOUNT_ISOLATION switched account does not apply old response or cursor`() =
        runTest {
            val local = seed()
            val oldDb = account.db
            val other = RecordsScenarios.OTHER_OWNER
            val api =
                object : MilestoneApi {
                    override suspend fun sync(body: MilestoneBatchDto): Response<BatchResultDto> {
                        account.databases.open(other)
                        return Response.success(
                            BatchResultDto(
                                listOf(
                                    BatchItemResultDto(
                                        body.items.single().mutationId,
                                        UUID.fromString(local.id),
                                        "APPLIED",
                                        1,
                                        null,
                                        clock.now(),
                                        null,
                                    ),
                                ),
                            ),
                        )
                    }

                    override suspend fun list(
                        cursor: String?,
                        limit: Int,
                    ): Response<MilestonePageDto> = error("account changed")
                }
            RecordsSyncAdapter(account.databases, api, clock, scheduler).run(oldDb, account.userId)
            assertTrue(
                account.db
                    .distanceMilestoneDao()
                    .keys(other.toString())
                    .isEmpty(),
            )
            assertTrue(account.outbox().isEmpty())
            assertNull(account.db.syncCursorDao().get(other.toString(), RecordsSyncAdapter.STREAM))
        }

    private fun DistanceMilestoneEntity.dto() =
        MilestoneDto(
            UUID.fromString(id),
            targetKey,
            catalogVersion,
            UUID.fromString(runId),
            cumulativeBeforeMeters,
            cumulativeAfterMeters,
            reachedAt,
            celebratedAt,
            revision ?: 1,
            clock.now(),
        )

    private fun json(body: String) =
        MockResponse
            .Builder()
            .code(200)
            .setHeader("Content-Type", "application/json")
            .body(body)
            .build()
}
