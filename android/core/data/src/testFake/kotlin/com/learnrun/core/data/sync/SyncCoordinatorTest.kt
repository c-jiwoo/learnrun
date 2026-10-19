package com.learnrun.core.data.sync

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.db.entity.SyncCursorEntity
import com.learnrun.core.data.network.FakeFoundationApi
import com.learnrun.core.data.network.FoundationApi
import com.learnrun.core.data.network.dto.BatchResultDto
import com.learnrun.core.data.network.dto.ConsentCreateDto
import com.learnrun.core.data.network.dto.ConsentRecordDto
import com.learnrun.core.data.network.dto.FoundationMutationDto
import com.learnrun.core.data.network.dto.FoundationStateDto
import com.learnrun.core.data.network.dto.GoogleSignInDto
import com.learnrun.core.data.network.dto.ProfilePatchDto
import com.learnrun.core.data.network.dto.ProfileViewDto
import com.learnrun.core.data.network.dto.RefreshRequestDto
import com.learnrun.core.data.network.dto.RunBatchDto
import com.learnrun.core.data.network.dto.RunPageDto
import com.learnrun.core.data.network.dto.RunSection
import com.learnrun.core.data.repository.ConsentRepositoryImpl
import com.learnrun.core.data.repository.ProfileRepositoryImpl
import com.learnrun.core.data.repository.RepositoryFixtures
import com.learnrun.core.data.repository.RunCompletionNotifier
import com.learnrun.core.data.repository.RunRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.model.GoalChangeValue
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.model.run.GapSource
import com.learnrun.core.domain.model.run.Split
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.port.GoalChangeInput
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.SyncPhase
import com.learnrun.core.domain.port.TrackingSupplement
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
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
import retrofit2.Response
import java.time.Duration
import java.util.UUID
import kotlin.random.Random

// T042. FakeFoundationApi가 fake flavor에만 있어 testFake에 둔다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SyncCoordinatorTest {
    private val clock = FixedClock(RunFixtures.START, RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(42)
    private val runId = RepositoryFixtures.WATCH_RUN_ID
    private lateinit var account: TestAccount
    private lateinit var fake: FakeFoundationApi
    private lateinit var api: RecordingApi
    private lateinit var runs: RunRepositoryImpl
    private lateinit var profiles: ProfileRepositoryImpl
    private lateinit var consents: ConsentRepositoryImpl
    private val scheduler = RecordingScheduler()

    @Before
    fun setUp() {
        account = TestAccount.open()
        fake = FakeFoundationApi(clock, userId = account.userId.value)
        api = RecordingApi(fake)
        val outbox = OutboxWriter(ids)
        runs = RunRepositoryImpl(account.databases, outbox, clock, ids, RunCompletionNotifier())
        profiles = ProfileRepositoryImpl(account.databases, outbox, clock, ids)
        consents = ConsentRepositoryImpl(account.databases, outbox, clock, ids)
    }

    @After
    fun tearDown() = account.close()

    private fun coordinator(refresher: SessionRefresher = SessionRefresher { false }) =
        SyncCoordinatorImpl(
            databases = account.databases,
            api = api,
            sessionRefresher = refresher,
            scheduler = scheduler,
            clock = clock,
            scope = CoroutineScope(SupervisorJob()),
            backoff = SyncBackoff(random = Random(1)),
        )

    private suspend fun finishedRun() {
        runs.start(RepositoryFixtures.maintenanceStart(runId = runId))
        runs.finish(runId, RepositoryFixtures.finished())
    }

    private suspend fun storedRun() = runs.observe(runId).first()!!

    @Test
    fun `동의 → profile → 기반 상태 → run 순서로 보낸다`() =
        runTest {
            // 일부러 run부터 만든다.
            finishedRun()
            profiles.patch(ProfilePatch(weeklyFrequency = Patch.Set(3)))
            profiles.reserveChange(GoalChangeInput(GoalChangeValue.WeeklyFrequency(4)))
            consents.record(ConsentKind.TRAINING, "v1")

            val coordinator = coordinator()
            coordinator.syncNow()

            assertEquals(listOf("recordConsent", "patchProfile", "syncFoundation", "syncRuns"), api.calls)
            assertTrue(account.outbox().isEmpty())
            assertEquals(SyncState.SYNCED, storedRun().syncState)
            assertTrue(fake.storedRun(runId.value)!!.tracking!!.endedAt != null)
            val status = coordinator.observeStatus().first()
            assertEquals(SyncPhase.IDLE, status.phase)
            assertEquals(0, status.pendingCount)
            assertEquals(clock.now(), status.lastSucceededAt)
        }

    @Test
    fun `기반 상태 ack를 받으면 outbox 삭제와 cursor 갱신을 같이 한다`() =
        runTest {
            profiles.patch(ProfilePatch(weeklyFrequency = Patch.Set(3)))
            profiles.reserveChange(GoalChangeInput(GoalChangeValue.WeeklyFrequency(4)))

            coordinator().syncNow()

            val cursor = account.db.syncCursorDao().get(account.userId.toString(), SyncCursorEntity.STREAM_FOUNDATION)
            assertEquals(1L, cursor?.revision)
            assertTrue(account.outbox().isEmpty())
        }

    @Test
    fun `ack 반영 중 cursor를 못 쓰면 outbox도 지우지 않는다`() =
        runTest {
            profiles.patch(ProfilePatch(weeklyFrequency = Patch.Set(3)))
            profiles.reserveChange(GoalChangeInput(GoalChangeValue.WeeklyFrequency(4)))
            account.failOn("sync_cursors")

            coordinator().syncNow()

            assertNull(account.db.syncCursorDao().get(account.userId.toString(), SyncCursorEntity.STREAM_FOUNDATION))
            assertEquals(listOf(OutboxKind.FOUNDATION), account.outbox().map { it.kind })
        }

    @Test
    fun `프로세스가 전송 중에 죽어 남은 SYNCING은 PENDING으로 되돌려 다시 보낸다`() =
        runTest {
            finishedRun()
            val dao = account.db.outboxDao()
            dao.listAll().forEach { dao.updateState(it.mutationId, SyncState.SYNCING, 1, null, null) }

            // 새 프로세스의 첫 전송이 네트워크 오류로 끝나도 SYNCING으로 남지 않는다.
            fake.failNext(FakeFoundationApi.Endpoint.SYNC_RUNS, FakeFoundationApi.Failure.Timeout)
            coordinator().syncNow()
            assertTrue(account.outbox().all { it.state == SyncState.RETRY })

            coordinator().syncNow()

            assertTrue(account.outbox().isEmpty())
            assertEquals(SyncState.SYNCED, storedRun().syncState)
        }

    @Test
    fun `401이면 refresh를 한 번 하고 다시 보낸다`() =
        runTest {
            var refreshToken = fake.signInGoogle(GoogleSignInDto(UUID.randomUUID(), "id-token")).body()!!.refreshToken
            var refreshCalls = 0
            val refresher =
                SessionRefresher {
                    refreshCalls++
                    val response = fake.refreshSession(RefreshRequestDto(refreshToken))
                    response.body()?.let { refreshToken = it.refreshToken }
                    response.isSuccessful
                }
            finishedRun()
            fake.expireSession()

            coordinator(refresher).syncNow()

            assertEquals(1, refreshCalls)
            assertTrue(account.outbox().isEmpty())
        }

    @Test
    fun `refresh 뒤에도 401이면 더 refresh하지 않고 재로그인이 필요하다고 남긴다`() =
        runTest {
            var refreshCalls = 0
            finishedRun()
            fake.expireSession()
            val coordinator = coordinator(SessionRefresher { refreshCalls++ == 0 })

            coordinator.syncNow()

            assertEquals(1, refreshCalls)
            val status = coordinator.observeStatus().first()
            assertEquals(SyncPhase.ACTION_REQUIRED, status.phase)
            assertEquals(DomainError.Unauthenticated, status.lastError)
            assertTrue(account.outbox().all { it.state == SyncState.PENDING })
        }

    @Test
    fun `영역 revision 충돌 409는 CONFLICT로 남겨 병합을 기다린다`() =
        runTest {
            finishedRun()
            val coordinator = coordinator()
            coordinator.syncNow()
            runs.supplementReport(runId, RepositoryFixtures.report())
            fake.bumpRunRevision(runId.value, RunSection.REPORT)
            // 다른 기기 변경분을 아직 못 받은 상황. 받으면 병합한다(T115, ConflictMergeAndRestoreTest).
            api.hideRunChanges = true

            coordinator.syncNow()

            assertEquals(listOf(SyncState.CONFLICT), account.outbox().map { it.state })
            assertEquals(SyncState.CONFLICT, storedRun().syncState)
            val status = coordinator.observeStatus().first()
            assertEquals(SyncPhase.ACTION_REQUIRED, status.phase)
            assertEquals(DomainError.Conflict("REVISION_CONFLICT"), status.lastError)
            // 충돌한 항목은 병합 전까지 다시 보내지 않는다.
            api.calls.clear()
            coordinator.syncNow()
            assertTrue(api.calls.isEmpty())
        }

    @Test
    fun `422는 수정이 필요하다고 남기고 재시도하지 않는다`() =
        runTest {
            finishedRun()
            fake.rejectRuns(runId.value)
            val coordinator = coordinator()

            coordinator.syncNow()

            assertTrue(account.outbox().all { it.state == SyncState.CONFLICT })
            val status = coordinator.observeStatus().first()
            assertEquals(SyncPhase.ACTION_REQUIRED, status.phase)
            assertEquals(DomainError.Validation("RUN_VALIDATION_FAILED"), status.lastError)
            assertTrue(scheduler.delays.none { it > Duration.ZERO })
        }

    @Test
    fun `일시 장애는 Retry-After 이상 지수 backoff로 다시 예약한다`() =
        runTest {
            finishedRun()
            fake.failNext(
                FakeFoundationApi.Endpoint.SYNC_RUNS,
                FakeFoundationApi.Failure.Http(503, "UNAVAILABLE", retryAfter = Duration.ofSeconds(120)),
            )
            val coordinator = coordinator()

            coordinator.syncNow()

            val rows = account.outbox()
            assertTrue(rows.all { it.state == SyncState.RETRY && it.attempts == 1 })
            assertTrue(rows.all { !it.nextAttemptAt!!.isBefore(clock.now().plusSeconds(120)) })
            assertTrue(scheduler.delays.last() >= Duration.ofSeconds(120))
            assertEquals(SyncPhase.RETRY_SCHEDULED, coordinator.observeStatus().first().phase)
            assertEquals(DomainError.Unavailable(Duration.ofSeconds(120)), coordinator.observeStatus().first().lastError)
        }

    @Test
    fun `ack 받은 revision보다 로컬이 앞서면 SYNCED로 표시하지 않는다`() =
        runTest {
            finishedRun()
            runs.supplementReport(runId, RepositoryFixtures.report())
            // 전송 중에 같은 tracking 영역이 다시 바뀐다.
            api.beforeSyncRuns = {
                runs.supplementTracking(runId, TrackingSupplement.Gap(listOf(Split(0, 1000.0, 370_000, 370.0)), GapSource.DEM))
            }

            coordinator().syncNow()

            assertEquals(SyncState.PENDING, storedRun().syncState)
            val left = account.outbox()
            assertTrue(left.isNotEmpty())
            assertTrue(left.all { it.state == SyncState.PENDING && it.entityId == runId.toString() })
            assertTrue(left.any { it.section == "tracking" && it.localRevision == 2L })
        }

    @Test
    fun `진행 중 run은 start만 보내고 tracking은 종료 뒤에 보낸다`() =
        runTest {
            runs.start(RepositoryFixtures.maintenanceStart(runId = runId))
            runs.appendTracking(runId, RepositoryFixtures.progressPatch())
            val coordinator = coordinator()

            coordinator.syncNow()

            assertNull(fake.storedRun(runId.value)!!.tracking)
            assertEquals(listOf("tracking"), account.outbox().map { it.section })
            assertEquals(SyncState.PENDING, storedRun().syncState)
            assertEquals(SyncPhase.WAITING, coordinator.observeStatus().first().phase)

            runs.finish(runId, RepositoryFixtures.finished())
            coordinator.syncNow()

            assertTrue(fake.storedRun(runId.value)!!.tracking!!.endedAt != null)
            assertTrue(account.outbox().isEmpty())
            assertEquals(SyncState.SYNCED, storedRun().syncState)
        }

    @Test
    fun `다른 계정 DB가 열려 있으면 이전 계정 예약 작업은 보내지 않는다`() =
        runTest {
            finishedRun()
            val other = Id(UUID.fromString("99999999-9999-4999-8999-999999999999"))

            coordinator().syncFor(other)

            assertTrue(api.calls.isEmpty())
            assertEquals(2, account.outbox().size)
        }
}

/** 호출 순서를 남기고 전송 중 끼어들 동작을 넣을 수 있는 FakeFoundationApi 래퍼. */
private class RecordingApi(
    private val delegate: FakeFoundationApi,
) : FoundationApi by delegate {
    val calls = mutableListOf<String>()
    var beforeSyncRuns: (suspend () -> Unit)? = null
    var hideRunChanges = false

    override suspend fun recordConsent(body: ConsentCreateDto): Response<ConsentRecordDto> {
        calls += "recordConsent"
        return delegate.recordConsent(body)
    }

    override suspend fun patchProfile(body: ProfilePatchDto): Response<ProfileViewDto> {
        calls += "patchProfile"
        return delegate.patchProfile(body)
    }

    override suspend fun syncFoundation(body: FoundationMutationDto): Response<FoundationStateDto> {
        calls += "syncFoundation"
        return delegate.syncFoundation(body)
    }

    override suspend fun listRuns(
        cursor: String?,
        limit: Int?,
    ): Response<RunPageDto> =
        if (hideRunChanges) Response.success(RunPageDto(emptyList(), cursor ?: "0", false)) else delegate.listRuns(cursor, limit)

    override suspend fun syncRuns(body: RunBatchDto): Response<BatchResultDto> {
        calls += "syncRuns"
        beforeSyncRuns?.invoke()
        return delegate.syncRuns(body)
    }
}

private class RecordingScheduler : SyncScheduler {
    val delays = mutableListOf<Duration>()

    override fun enqueue(
        userId: Id,
        delay: Duration,
    ) {
        delays += delay
    }

    override fun cancel(userId: Id) = Unit
}
