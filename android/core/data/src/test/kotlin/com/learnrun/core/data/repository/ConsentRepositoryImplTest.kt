package com.learnrun.core.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.network.FoundationApi
import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.BatchItemResultDto
import com.learnrun.core.data.network.dto.BatchResultDto
import com.learnrun.core.data.network.dto.ConsentCreateDto
import com.learnrun.core.data.network.dto.ConsentDocumentDto
import com.learnrun.core.data.network.dto.ConsentRecordDto
import com.learnrun.core.data.network.dto.ConsentWithdrawDto
import com.learnrun.core.data.network.dto.ErrorBodyDto
import com.learnrun.core.data.network.dto.ErrorDto
import com.learnrun.core.data.network.dto.RunBatchDto
import com.learnrun.core.data.network.dto.RunPageDto
import com.learnrun.core.data.network.dto.RunSection
import com.learnrun.core.data.network.dto.RunStartDto
import com.learnrun.core.data.sync.ConsentDocumentStore
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.data.sync.ReconsentMarks
import com.learnrun.core.data.sync.SyncBackoff
import com.learnrun.core.data.sync.SyncCoordinatorImpl
import com.learnrun.core.data.sync.SyncScheduler
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.model.consent.ConsentStatus
import com.learnrun.core.domain.port.SyncPhase
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response
import java.io.IOException
import java.lang.reflect.Proxy
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.random.Random

// T120. flavor와 상관없이 돌도록 동의·run endpoint만 흉내 내는 [ConsentServerStub]을 쓴다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ConsentRepositoryImplTest {
    private val clock = FixedClock(RunFixtures.START, RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(7)
    private lateinit var account: TestAccount
    private lateinit var server: ConsentServerStub
    private lateinit var documents: ConsentDocumentStore
    private lateinit var marks: ReconsentMarks
    private lateinit var consents: ConsentRepositoryImpl
    private lateinit var runs: RunRepositoryImpl
    private lateinit var coordinator: SyncCoordinatorImpl

    @Before
    fun setUp() {
        account = TestAccount.open()
        server = ConsentServerStub { clock.now() }
        val outbox = OutboxWriter(ids)
        marks = ReconsentMarks(prefs())
        documents = ConsentDocumentStore(server, marks)
        consents = ConsentRepositoryImpl(account.databases, outbox, clock, ids, documents)
        runs = RunRepositoryImpl(account.databases, outbox, clock, ids, RunCompletionNotifier(), consents)
        coordinator =
            SyncCoordinatorImpl(
                databases = account.databases,
                api = server,
                sessionRefresher = { false },
                scheduler = NoopScheduler,
                clock = clock,
                scope = CoroutineScope(SupervisorJob()),
                backoff = SyncBackoff(random = Random(1)),
                outbox = outbox,
                consentDocuments = documents,
            )
    }

    @After
    fun tearDown() = account.close()

    private fun prefs() = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("reconsent-test", Context.MODE_PRIVATE)

    private suspend fun effective(kind: ConsentKind = ConsentKind.AI_FEEDBACK) = consents.observeEffective().first().of(kind)

    private suspend fun startRun(
        number: Int,
        forgedConsentId: Id? = null,
    ): Id {
        val runId = RunFixtures.runId(number)
        val request = RepositoryFixtures.maintenanceStart(runId = runId, startedAt = clock.now())
        val snapshot = request.startSnapshot!!.copy(aiConsentId = forgedConsentId)
        // startedAt이 없으면 이 기기에서 지금 시작하는 run이다.
        runs.start(request.copy(startedAt = null, startSnapshot = snapshot)).getOrNull()!!
        return runId
    }

    private suspend fun storedStart(runId: Id) = runs.observe(runId).first()!!.start

    @Test
    fun `offline 철회는 바로 막고 동기화 대기로 보이다가 서버에 반영되면 대기 표시가 사라진다`() =
        runTest {
            consents.refreshDocuments()
            consents.record(ConsentKind.AI_FEEDBACK, "v1")
            coordinator.syncNow()
            val serverId = effective().consentId!!
            assertEquals(server.records.single().id, serverId.value)

            server.offline = true
            clock.advance(Duration.ofMinutes(10))
            val observedAt = clock.now()
            val withdrawn = consents.withdraw(serverId).getOrNull()!!

            // 서버에 닿지 않아도 바로 철회로 보고 시작 snapshot에서 뺀다.
            assertEquals(observedAt, withdrawn.withdrawalObservedAt)
            assertNull(withdrawn.withdrawnAt)
            assertEquals(ConsentStatus.WITHDRAWN, effective().status)
            assertTrue(effective().awaitingSync)
            assertNull(consents.snapshotAtStart().aiConsentId)
            val run = startRun(1)
            assertNull(storedStart(run).aiConsentId)

            coordinator.syncNow()
            assertTrue(effective().awaitingSync)

            server.offline = false
            clock.advance(Duration.ofMinutes(5))
            coordinator.syncNow()

            val synced = account.db.consentRecordDao().get(serverId.toString())!!
            // 효력 시각은 기기 철회 시각이다(서버 수신 시각보다 이르다).
            assertEquals(observedAt, synced.withdrawnAt)
            assertEquals(observedAt, synced.withdrawalObservedAt)
            assertEquals(ConsentStatus.WITHDRAWN, effective().status)
            assertTrue(!effective().awaitingSync)
        }

    @Test
    fun `동의 outbox가 run보다 먼저 가고 run start는 서버 동의 id로 간다`() =
        runTest {
            consents.refreshDocuments()
            val local = consents.record(ConsentKind.AI_FEEDBACK, "v1").getOrNull()!!
            val runId = startRun(1)
            assertEquals(local.id, storedStart(runId).aiConsentId)

            coordinator.syncNow()

            val sends = server.calls.filter { it == "recordConsent" || it == "syncRuns" }
            assertEquals(listOf("recordConsent", "syncRuns"), sends)
            val serverConsentId = server.records.single().id
            assertEquals(serverConsentId, server.startOf(runId.value).aiConsentId)
            assertEquals(serverConsentId, storedStart(runId).aiConsentId?.value)
            assertTrue(account.outbox().isEmpty())
        }

    @Test
    fun `과거 run의 동의 참조는 철회·재동의 뒤에도 바뀌지 않고 호출한 쪽 값도 쓰지 않는다`() =
        runTest {
            consents.refreshDocuments()
            val first = consents.record(ConsentKind.AI_FEEDBACK, "v1").getOrNull()!!
            val before = startRun(1)

            clock.advance(Duration.ofMinutes(1))
            consents.withdraw(first.id)
            // 호출한 쪽이 넘긴 동의 id는 무시하고 시작 당시 저장소 값을 복사한다.
            val afterWithdraw = startRun(2, forgedConsentId = first.id)

            clock.advance(Duration.ofMinutes(1))
            val second = consents.record(ConsentKind.AI_FEEDBACK, "v1").getOrNull()!!
            val afterReconsent = startRun(3)

            assertNotEquals(first.id, second.id)
            assertEquals(first.id, storedStart(before).aiConsentId)
            assertNull(storedStart(afterWithdraw).aiConsentId)
            assertEquals(second.id, storedStart(afterReconsent).aiConsentId)
            // 선택 동의를 받지 않았으면 trainingConsentId는 비어 있다.
            assertNull(storedStart(afterReconsent).trainingConsentId)
        }

    @Test
    fun `새 문구가 발효되면 RECONSENT_REQUIRED로 보고 시작 snapshot에 넣지 않는다`() =
        runTest {
            consents.refreshDocuments()
            val old = consents.record(ConsentKind.AI_FEEDBACK, "v1").getOrNull()!!
            assertEquals(ConsentStatus.GRANTED, effective().status)

            server.publish(ConsentKind.AI_FEEDBACK, "v2")
            assertTrue(consents.refreshDocuments() is DomainResult.Success)

            assertEquals(ConsentStatus.RECONSENT_REQUIRED, effective().status)
            assertEquals(old.id, effective().consentId)
            assertNull(consents.snapshotAtStart().aiConsentId)
            assertEquals(
                "v2",
                consents
                    .observeDocuments()
                    .first()
                    .single { it.kind == ConsentKind.AI_FEEDBACK }
                    .textVersion,
            )

            // 옛 문구로는 다시 동의할 수 없다.
            val stale = consents.record(ConsentKind.AI_FEEDBACK, "v1")
            assertEquals(DomainError.Conflict(ConsentRepositoryImpl.CONSENT_VERSION_CHANGED), (stale as DomainResult.Failure).error)

            clock.advance(Duration.ofMinutes(1))
            val renewed = consents.record(ConsentKind.AI_FEEDBACK, "v2").getOrNull()!!
            assertEquals(ConsentStatus.GRANTED, effective().status)
            assertEquals(renewed.id, consents.snapshotAtStart().aiConsentId)
            // 이전 행은 지우지 않는다(data-model 14절).
            assertNotNull(account.db.consentRecordDao().get(old.id.toString()))
        }

    @Test
    fun `문구 목록을 못 받으면 Offline이고 이전 효력 계산을 그대로 둔다`() =
        runTest {
            consents.refreshDocuments()
            consents.record(ConsentKind.AI_FEEDBACK, "v1")
            server.offline = true

            assertEquals(DomainError.Offline, (consents.refreshDocuments() as DomainResult.Failure).error)
            assertEquals(ConsentStatus.GRANTED, effective().status)
        }

    @Test
    fun `서버가 CONSENT_VERSION_CHANGED로 거절하면 로컬 동의와 outbox 행을 지우고 문구를 다시 받는다`() =
        runTest {
            consents.refreshDocuments()
            val local = consents.record(ConsentKind.AI_FEEDBACK, "v1").getOrNull()!!
            consents.withdraw(local.id)
            // 앱이 모르는 사이 새 문구가 발효됐다.
            server.publish(ConsentKind.AI_FEEDBACK, "v2")

            coordinator.syncNow()

            assertTrue(account.outbox().isEmpty())
            assertNull(account.db.consentRecordDao().get(local.id.toString()))
            assertTrue(server.records.isEmpty())
            assertEquals(ConsentStatus.NOT_GRANTED, effective().status)
            assertEquals(
                "v2",
                consents
                    .observeDocuments()
                    .first()
                    .single { it.kind == ConsentKind.AI_FEEDBACK }
                    .textVersion,
            )
            assertNotEquals(SyncPhase.ACTION_REQUIRED, coordinator.observeStatus().first().phase)
        }

    @Test
    fun `서버가 옛 문구라 지운 활성 동의는 동의 id 없이 RECONSENT_REQUIRED로 남고 현재 문구로 동의하면 풀린다`() =
        runTest {
            consents.refreshDocuments()
            val local = consents.record(ConsentKind.AI_FEEDBACK, "v1").getOrNull()!!
            // offline 동의를 보내기 전에 새 문구가 발효됐다.
            server.publish(ConsentKind.AI_FEEDBACK, "v2")

            coordinator.syncNow()

            assertNull(account.db.consentRecordDao().get(local.id.toString()))
            assertEquals(ConsentStatus.RECONSENT_REQUIRED, effective().status)
            assertNull(effective().consentId)
            assertNull(consents.snapshotAtStart().aiConsentId)
            // 앱을 다시 실행해도 남는다.
            assertEquals(mapOf(ConsentKind.AI_FEEDBACK to local.agreedAt), ReconsentMarks(prefs()).of(account.userId))

            clock.advance(Duration.ofMinutes(1))
            consents.record(ConsentKind.AI_FEEDBACK, "v2")
            assertEquals(ConsentStatus.GRANTED, effective().status)
            assertTrue(ReconsentMarks(prefs()).of(account.userId).isEmpty())
        }

    @Test
    fun `지운 동의의 재동의를 거절하면 표시만 지우고 미동의가 된다`() =
        runTest {
            consents.refreshDocuments()
            consents.record(ConsentKind.TRAINING, "v1")
            server.publish(ConsentKind.TRAINING, "v2")
            coordinator.syncNow()
            assertEquals(ConsentStatus.RECONSENT_REQUIRED, effective(ConsentKind.TRAINING).status)

            consents.clearReconsent(ConsentKind.TRAINING)

            assertEquals(ConsentStatus.NOT_GRANTED, effective(ConsentKind.TRAINING).status)
            assertTrue(account.outbox().isEmpty())
            assertTrue(server.records.isEmpty())
        }

    @Test
    fun `offline 동의는 기기 동의 시각을 agreedObservedAt으로 보내 서버 agreedAt이 된다`() =
        runTest {
            consents.refreshDocuments()
            val agreedAt = clock.now()
            consents.record(ConsentKind.AI_FEEDBACK, "v1")
            clock.advance(Duration.ofMinutes(30))

            coordinator.syncNow()

            val stored = server.records.single()
            assertEquals(agreedAt, stored.agreedAt)
            assertEquals(clock.now(), stored.serverReceivedAt)
            val local = account.db.consentRecordDao().get(stored.id.toString())!!
            assertEquals(agreedAt, local.agreedAt)
        }
}

/** 서버 동의 API(ConsentService)와 같은 규칙으로 응답하는 stub. run은 start만 받는다. */
private class ConsentServerStub(
    private val now: () -> Instant,
) : FoundationApi by unsupportedApi() {
    val calls = mutableListOf<String>()
    val records = mutableListOf<ConsentRecordDto>()
    private val starts = mutableMapOf<UUID, RunStartDto>()
    private val documents =
        mutableMapOf(
            ConsentKind.AI_FEEDBACK to "v1",
            ConsentKind.TRAINING to "v1",
        )
    var offline = false

    fun publish(
        kind: ConsentKind,
        version: String,
    ) {
        documents[kind] = version
    }

    fun startOf(runId: UUID): RunStartDto = starts.getValue(runId)

    private fun <T> answer(
        name: String,
        block: () -> Response<T>,
    ): Response<T> {
        calls += name
        if (offline) throw IOException("offline")
        return block()
    }

    override suspend fun getConsentDocuments(): Response<List<ConsentDocumentDto>> =
        answer("getConsentDocuments") {
            Response.success(
                documents.map { (kind, version) ->
                    ConsentDocumentDto(kind.name, version, Instant.EPOCH, kind == ConsentKind.AI_FEEDBACK, "${kind.name} $version")
                },
            )
        }

    override suspend fun recordConsent(body: ConsentCreateDto): Response<ConsentRecordDto> =
        answer("recordConsent") {
            val kind = ConsentKind.valueOf(body.kind)
            if (documents[kind] != body.textVersion) return@answer error(409, "CONSENT_VERSION_CHANGED")
            val existing = records.firstOrNull { it.kind == body.kind && it.textVersion == body.textVersion && it.withdrawnAt == null }
            val agreedAt = body.agreedObservedAt?.let { minOf(it, now()) } ?: now()
            val record = existing ?: ConsentRecordDto(UUID.randomUUID(), body.kind, body.textVersion, agreedAt, null, null, now())
            if (existing == null) records += record
            Response.success(201, record)
        }

    override suspend fun withdrawConsent(
        consentId: UUID,
        body: ConsentWithdrawDto,
    ): Response<ConsentRecordDto> =
        answer("withdrawConsent") {
            val index = records.indexOfFirst { it.id == consentId }
            if (index < 0) return@answer error(404, "NOT_FOUND")
            val record = records[index]
            if (record.withdrawnAt != null) return@answer Response.success(record)
            val withdrawnAt = maxOf(minOf(body.observedAt, now()), record.agreedAt)
            records[index] = record.copy(withdrawnAt = withdrawnAt, withdrawalObservedAt = body.observedAt)
            Response.success(records[index])
        }

    override suspend fun syncRuns(body: RunBatchDto): Response<BatchResultDto> =
        answer("syncRuns") {
            val results =
                body.items.map { item ->
                    if (item.section == RunSection.START) {
                        starts[item.runId] = NetworkJson.json.decodeFromJsonElement<RunStartDto>(item.payload)
                    }
                    BatchItemResultDto(item.mutationId, item.runId, "APPLIED", 1, 1, now(), null)
                }
            Response.success(BatchResultDto(results))
        }

    override suspend fun listRuns(
        cursor: String?,
        limit: Int?,
    ): Response<RunPageDto> = answer("listRuns") { Response.success(RunPageDto(emptyList(), cursor ?: "0", hasMore = false)) }

    private fun <T> error(
        status: Int,
        code: String,
    ): Response<T> {
        val body =
            NetworkJson.json.encodeToString(
                ErrorDto.serializer(),
                ErrorDto(ErrorBodyDto(code, code, "stub", JsonObject(emptyMap()))),
            )
        return Response.error(status, body.toResponseBody("application/json".toMediaType()))
    }
}

private fun unsupportedApi(): FoundationApi =
    Proxy.newProxyInstance(FoundationApi::class.java.classLoader, arrayOf(FoundationApi::class.java)) { _, method, _ ->
        throw UnsupportedOperationException(method.name)
    } as FoundationApi

private object NoopScheduler : SyncScheduler {
    override fun enqueue(
        userId: Id,
        delay: Duration,
    ) = Unit

    override fun cancel(userId: Id) = Unit
}
