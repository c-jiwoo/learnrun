package com.learnrun.core.data.feedback

import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.port.FeedbackEmptyReason
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.core.domain.port.SyncPhase
import com.learnrun.core.domain.port.SyncReason
import com.learnrun.core.domain.port.SyncStatus
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

// T022: Room 결과를 FeedbackView로 바꾸고, 재열람은 요청을 만들지 않으며, 증분 조회 cursor를 저장한다. 동의 상태별 표시는 FeedbackConsentViewTest가 본다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DefaultFeedbackRepositoryTest {
    private lateinit var account: TestAccount
    private val api = StubFeedbackApi()
    private val sync = StubSyncCoordinator()
    private val clock = FixedClock(Instant.parse("2026-10-22T06:30:00Z"), ZoneId.of("Asia/Seoul"))
    private val runId = Id(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000001"))
    private lateinit var repository: DefaultFeedbackRepository

    @Before
    fun setUp() {
        account = TestAccount.open()
        FeedbackTestRuns.insert(account, runId.toString())
        repository =
            DefaultFeedbackRepository(
                databases = account.databases,
                api = api,
                syncCoordinator = sync,
                consents = StubConsentRepository(),
                clock = clock,
                scope = scope,
                outbox = OutboxWriter(SeededIdGenerator(10066)),
            )
    }

    // 저장소가 init에서 띄운 동기화 구독을 테스트마다 끝낸다. 남겨 두면 DB를 닫은 뒤 예외가 다음 테스트로 샌다.
    private val scope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher())

    @After
    fun tearDown() {
        runBlocking { scope.coroutineContext.job.cancelAndJoin() }
        account.close()
    }

    @Test
    fun `행이 없으면 Waiting이고 관찰만으로는 요청을 만들지 않는다`() =
        runTest {
            assertEquals(FeedbackView.Waiting, repository.observe(runId).first())
            assertEquals(0, api.ensureCalls)
            assertEquals(0, api.getCalls)
        }

    @Test
    fun `보강 요청으로 받은 GENERATED는 Ready로 보인다`() =
        runTest {
            api.ensureResponse = view("GENERATED", listOf("오늘 목표 페이스 안에서 82% 달렸어요."))

            assertTrue(repository.request(runId) is DomainResult.Success)

            val ready = repository.observe(runId).first() as FeedbackView.Ready
            assertEquals(listOf("오늘 목표 페이스 안에서 82% 달렸어요."), ready.sentences)
            assertEquals(false, ready.helpful)
            assertEquals(null, ready.shownOnResultAt)
            assertEquals(1, api.ensureCalls)
        }

    @Test
    fun `서버 상태를 화면 상태로 바꾼다`() =
        runTest {
            val store = account.db.feedbackDao()
            store.upsertResult(entity(FeedbackStatusCode.NO_CONSENT))
            assertEquals(FeedbackView.ConsentOff, repository.observe(runId).first())
            store.upsertResult(entity(FeedbackStatusCode.TIMED_OUT))
            assertEquals(FeedbackView.Empty(FeedbackEmptyReason.TIMED_OUT), repository.observe(runId).first())
            store.upsertResult(entity(FeedbackStatusCode.REQUESTING))
            assertEquals(FeedbackView.Waiting, repository.observe(runId).first())
        }

    @Test
    fun `상세를 열 때 반영된 run의 결과가 없으면 한 번 받아 오고 30초 안에는 다시 묻지 않는다`() =
        runTest {
            markSynced(runId.toString())
            api.getResponse = view("GENERATED", listOf("늦게 왔어요."))

            repository.refreshPending(runId)
            repository.refreshPending(runId)

            assertEquals(1, api.getCalls)
            assertEquals(listOf("늦게 왔어요."), (repository.observe(runId).first() as FeedbackView.Ready).sentences)
            // 이미 최종 상태면 30초가 지나도 묻지 않는다.
            clock.advance(java.time.Duration.ofSeconds(31))
            repository.refreshPending(runId)
            assertEquals(1, api.getCalls)
        }

    @Test
    fun `진행 중이면 30초가 지난 뒤 다시 받아 온다`() =
        runTest {
            markSynced(runId.toString())
            account.db.feedbackDao().upsertResult(entity(FeedbackStatusCode.REQUESTING))

            repository.refreshPending(runId)
            clock.advance(java.time.Duration.ofSeconds(10))
            repository.refreshPending(runId)
            clock.advance(java.time.Duration.ofSeconds(21))
            repository.refreshPending(runId)

            assertEquals(2, api.getCalls)
        }

    @Test
    fun `서버 오류나 오프라인이면 간격을 걸지 않아 바로 다시 묻는다`() =
        runTest {
            markSynced(runId.toString())
            api.getStatus = 503

            repository.refreshPending(runId)
            repository.refreshPending(runId)

            assertEquals(2, api.getCalls)
            // 서버가 판단한 응답(404: 요청 행 아직 없음)은 30초 간격을 건다.
            api.getStatus = 404
            repository.refreshPending(runId)
            repository.refreshPending(runId)
            assertEquals(3, api.getCalls)
        }

    @Test
    fun `상세 진입과 동기화 뒤 재조회가 같은 run을 동시에 불러도 한 번만 묻는다`() =
        runTest {
            markSynced(runId.toString(), endedAt = clock.now().minusSeconds(60))
            api.pages += FeedbackPageDto(emptyList(), "c1", false)
            val gate = CompletableDeferred<Unit>()
            api.getGate = gate

            val detail = launch { repository.refreshPending(runId) }
            // 상세 진입 조회가 서버 응답을 기다리는 중일 때 동기화를 시작한다. 같이 띄우면 Room 조회가 끝나는 순서에 따라 동기화가 먼저 물을 수 있다.
            withContext(Dispatchers.Default) { withTimeout(5_000) { while (api.getCalls == 0) delay(10) } }
            val sync = launch { repository.syncChanges() }
            // 동기화 뒤 재조회가 같은 run을 만난다. 조회 중이라 건너뛰고 끝나야 한다. 두 번 물으면 바로 빠져나와 아래 assert에서 실패한다.
            withContext(Dispatchers.Default) { withTimeout(5_000) { while (!sync.isCompleted && api.getCalls < 2) delay(10) } }
            gate.complete(Unit)
            detail.join()
            sync.join()

            assertEquals(1, api.getCalls)
        }

    @Test
    fun `반영 전이거나 무효 측정이거나 동의 참조가 없는 run은 상세를 열어도 묻지 않는다`() =
        runTest {
            repository.refreshPending(runId)
            val invalid = Id(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000003"))
            FeedbackTestRuns.insert(account, invalid.toString())
            FeedbackTestRuns.insertMeasurement(account, invalid.toString(), valid = false)
            markSynced(invalid.toString())
            repository.refreshPending(invalid)
            val noConsent = Id(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000004"))
            FeedbackTestRuns.insert(account, noConsent.toString(), aiConsentId = null)
            markSynced(noConsent.toString())
            repository.refreshPending(noConsent)

            assertEquals(0, api.getCalls)
        }

    @Test
    fun `증분 조회 뒤 하루 안에 끝난 결과 없는 run을 최근 3개까지만 받아 온다`() =
        runTest {
            val ids = (5..8).map { Id(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-00000000000$it")) }
            ids.forEachIndexed { i, id ->
                FeedbackTestRuns.insert(account, id.toString())
                markSynced(id.toString(), endedAt = clock.now().minusSeconds(60L * (i + 1)))
            }
            // 이미 생성된 run과 하루가 넘은 run(setUp의 runId)은 받지 않는다.
            markSynced(runId.toString())
            api.pages += FeedbackPageDto(emptyList(), "c1", false)

            repository.syncChanges()

            assertEquals(ids.take(3).map { UUID.fromString(it.toString()) }, api.gets)
        }

    @Test
    fun `기기 측정 결과가 무효면 서버 응답 없이 NOT_APPLICABLE이다`() =
        runTest {
            FeedbackTestRuns.insertMeasurement(account, runId.toString(), valid = false)
            assertEquals(FeedbackView.Empty(FeedbackEmptyReason.NOT_APPLICABLE), repository.observe(runId).first())
        }

    @Test
    fun `유효 측정 결과는 평소처럼 서버 상태를 보인다`() =
        runTest {
            FeedbackTestRuns.insertMeasurement(account, runId.toString(), valid = true)
            assertEquals(FeedbackView.Waiting, repository.observe(runId).first())
        }

    @Test
    fun `측정 run은 결과 화면에 AI 자리가 없고 다른 run은 있다`() =
        runTest {
            val assessment = Id(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000002"))
            FeedbackTestRuns.insert(account, assessment.toString(), kind = "ASSESSMENT")
            assertEquals(false, repository.opensOnResultScreen(assessment))
            assertEquals(true, repository.opensOnResultScreen(runId))
        }

    @Test
    fun `결과 화면 진입 시각은 처음 값을 돌려주고 문장 노출과 도움이 됐어요가 Ready에 반영된다`() =
        runTest {
            account.db.feedbackDao().upsertResult(entity(FeedbackStatusCode.GENERATED, listOf("잘 달렸어요.")))
            val first = clock.now()

            assertEquals(first, repository.markResultOpened(runId, first))
            assertEquals(first, repository.markResultOpened(runId, first.plusSeconds(30)))
            repository.markShownOnResult(runId, first.plusSeconds(2))
            repository.markHelpful(runId, first.plusSeconds(5))

            val ready = repository.observe(runId).first() as FeedbackView.Ready
            assertEquals(first.plusSeconds(2), ready.shownOnResultAt)
            assertEquals(true, ready.helpful)
        }

    @Test
    fun `증분 조회는 받은 결과를 저장하고 다음에는 저장한 cursor로 이어 받는다`() =
        runTest {
            api.pages.add(FeedbackPageDto(items = listOf(view("GENERATED", listOf("잘 달렸어요."))), nextCursor = "c-1", hasMore = false))
            api.pages.add(FeedbackPageDto(items = emptyList(), nextCursor = "c-1", hasMore = false))

            assertTrue(repository.syncChanges() is DomainResult.Success)
            assertTrue(repository.syncChanges() is DomainResult.Success)

            assertEquals(listOf(null, "c-1"), api.cursors)
            assertTrue(repository.observe(runId).first() is FeedbackView.Ready)
        }

    @Test
    fun `run 행이 없어 저장하지 못한 결과가 있으면 cursor를 올리지 않고 run이 생긴 뒤 다시 받아 저장한다`() =
        runTest {
            val laterRun = Id(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000099"))
            val orphan = view("GENERATED", listOf("다른 기기 run")).copy(runId = UUID.fromString(laterRun.toString()))
            api.pages.add(
                FeedbackPageDto(items = listOf(view("GENERATED", listOf("잘 달렸어요.")), orphan), nextCursor = "c-1", hasMore = true),
            )
            api.pages.add(FeedbackPageDto(items = emptyList(), nextCursor = "c-2", hasMore = false))

            assertTrue(repository.syncChanges() is DomainResult.Success)
            // 뒤 페이지는 계속 받지만 cursor는 건너뛴 결과가 있던 페이지에 머문다.
            assertEquals(listOf(null, "c-1"), api.cursors)
            assertTrue(repository.observe(runId).first() is FeedbackView.Ready)
            assertEquals(FeedbackView.Waiting, repository.observe(laterRun).first())

            FeedbackTestRuns.insert(account, laterRun.toString())
            api.pages.add(FeedbackPageDto(items = listOf(orphan), nextCursor = "c-2", hasMore = false))
            assertTrue(repository.syncChanges() is DomainResult.Success)

            assertEquals(listOf(null, "c-1", null), api.cursors)
            assertEquals(listOf("다른 기기 run"), (repository.observe(laterRun).first() as FeedbackView.Ready).sentences)
        }

    @Test
    fun `run의 보낼 영역이 모두 서버에 반영돼야 polling 조건이 참이 된다`() =
        runTest {
            val dao = account.db.feedbackDao()
            assertEquals(false, dao.observeRunSynced(runId.toString()).first())

            account.db.openHelper.writableDatabase
                .execSQL("UPDATE runs SET sync_state = 'SYNCED' WHERE id = '$runId'")

            assertEquals(true, dao.observeRunSynced(runId.toString()).first())
        }

    @Test
    fun `동기화가 새로 성공하면 증분 조회를 이어서 부른다`() =
        runTest {
            api.pages.add(FeedbackPageDto(items = emptyList(), nextCursor = "c-1", hasMore = false))

            sync.status.value = sync.status.value.copy(phase = SyncPhase.IDLE, lastSucceededAt = clock.now())

            // 증분 조회는 Room 작업을 거쳐 다른 스레드에서 끝난다.
            withContext(Dispatchers.Default) { withTimeout(2_000) { while (api.cursors.isEmpty()) delay(10) } }
            assertEquals(listOf<String?>(null), api.cursors)
        }

    private fun markSynced(
        id: String,
        endedAt: Instant? = null,
    ) {
        val ended = endedAt?.let { ", ended_at = ${it.toEpochMilli()}" } ?: ""
        account.db.openHelper.writableDatabase
            .execSQL("UPDATE runs SET sync_state = 'SYNCED'$ended WHERE id = '$id'")
    }

    private fun view(
        status: String,
        sentences: List<String> = emptyList(),
    ) = FeedbackViewDto(
        runId = UUID.fromString(runId.toString()),
        status = status,
        sentences = sentences,
        displayOnResult = status == "GENERATED",
        requestedAt = clock.now(),
        generatedAt = if (status == "GENERATED") clock.now().plusSeconds(2) else null,
        revision = 1,
        updatedAt = clock.now().plusSeconds(2),
    )

    private fun entity(
        status: FeedbackStatusCode,
        sentences: List<String> = emptyList(),
    ) = FeedbackEntity(
        runId = runId.toString(),
        status = status,
        sentences = sentences,
        displayOnResult = false,
        requestedAt = clock.now(),
        generatedAt = if (status == FeedbackStatusCode.GENERATED) clock.now() else null,
        revision = 1,
        updatedAt = clock.now(),
    )

    private class StubFeedbackApi : FeedbackApi {
        var ensureCalls = 0
        var getCalls = 0
        var ensureResponse: FeedbackViewDto? = null
        var getResponse: FeedbackViewDto? = null
        var getStatus = 404
        var getGate: CompletableDeferred<Unit>? = null
        val gets = mutableListOf<UUID>()
        val pages = ArrayDeque<FeedbackPageDto>()
        val cursors = mutableListOf<String?>()

        override suspend fun getRunFeedback(runId: UUID): Response<FeedbackViewDto> {
            getCalls++
            gets += runId
            getGate?.await()
            return getResponse?.let { Response.success(it) } ?: Response.error(getStatus, "{}".toResponseBody())
        }

        override suspend fun ensureRunFeedback(runId: UUID): Response<FeedbackViewDto> {
            ensureCalls++
            return ensureResponse?.let { Response.success(202, it) } ?: Response.error(409, "{}".toResponseBody())
        }

        override suspend fun putFeedbackReaction(
            runId: UUID,
            body: FeedbackReactionPutDto,
        ): Response<FeedbackReactionDto> = Response.error(409, "{}".toResponseBody())

        override suspend fun listFeedbackChanges(
            cursor: String?,
            limit: Int,
        ): Response<FeedbackPageDto> {
            cursors += cursor
            return Response.success(pages.removeFirst())
        }
    }

    private class StubSyncCoordinator : SyncCoordinator {
        val status = MutableStateFlow(SyncStatus(SyncPhase.IDLE, 0, null, null))

        override fun requestSync(reason: SyncReason) = Unit

        override fun observeStatus(): Flow<SyncStatus> = status
    }
}
