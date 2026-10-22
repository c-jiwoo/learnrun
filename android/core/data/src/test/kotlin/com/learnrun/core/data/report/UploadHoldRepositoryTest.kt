package com.learnrun.core.data.report

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.network.FoundationApi
import com.learnrun.core.data.network.dto.BatchItemResultDto
import com.learnrun.core.data.network.dto.BatchResultDto
import com.learnrun.core.data.network.dto.RunBatchDto
import com.learnrun.core.data.network.dto.RunPageDto
import com.learnrun.core.data.network.dto.RunSection
import com.learnrun.core.data.repository.RepositoryFixtures
import com.learnrun.core.data.repository.RunCompletionNotifier
import com.learnrun.core.data.repository.RunRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.repository.transact
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.data.sync.SyncBackoff
import com.learnrun.core.data.sync.SyncCoordinatorImpl
import com.learnrun.core.data.sync.SyncScheduler
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.GapSource
import com.learnrun.core.domain.model.run.Split
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.core.domain.port.SyncPhase
import com.learnrun.core.domain.port.SyncReason
import com.learnrun.core.domain.port.SyncStatus
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.domain.port.TrackingSupplement
import com.learnrun.core.domain.report.DiscardOutcome
import com.learnrun.core.domain.report.JudgementSkippedReason
import com.learnrun.core.domain.report.ReleaseStaleUploadHolds
import com.learnrun.core.domain.report.ReportDetail
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response
import java.lang.reflect.Proxy
import java.time.Duration
import java.util.UUID
import kotlin.random.Random

// T085: 짧은 기록 전송 보류(FR-006, research 15절, data-model 5절). 001 sync·outbox와 같이 본다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UploadHoldRepositoryTest {
    private val clock = FixedClock(RunFixtures.START, RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(85)
    private val runId = RepositoryFixtures.WATCH_RUN_ID
    private val otherRunId = Id(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000085"))
    private lateinit var account: TestAccount
    private lateinit var outbox: OutboxWriter
    private lateinit var runs: RunRepositoryImpl
    private lateinit var server: HoldServerStub
    private lateinit var coordinator: SyncCoordinatorImpl
    private lateinit var wakeups: RecordingSync
    private lateinit var holds: UploadHoldRepositoryImpl

    @Before
    fun setUp() {
        account = TestAccount.open()
        outbox = OutboxWriter(ids)
        runs = RunRepositoryImpl(account.databases, outbox, clock, ids, RunCompletionNotifier(), account.consents(outbox, clock, ids))
        server = HoldServerStub()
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
            )
        wakeups = RecordingSync()
        holds = UploadHoldRepositoryImpl(account.databases, clock, wakeups)
    }

    @After
    fun tearDown() = account.close()

    /** 2분·300m에서 끝난 짧은 기록. 004 목표는 채우지 못했다. */
    private fun shortResult(): TrackingResult =
        TrackingResult(
            Tracking.empty().copy(
                endedAt = RunFixtures.START.plusSeconds(120),
                elapsedMs = 120_000,
                movingMs = 115_000,
                distanceMeters = 300.0,
                averagePaceSecPerKm = 383.333,
                trackingEndReason = TrackingEndReason.USER,
                completed = false,
                trackingRuleVersion = "006-1",
            ),
        )

    /** 종료 처리 뒤 009·004가 더하는 보충 묶음·report·judgement를 모두 쓴 짧은 기록. */
    private suspend fun heldRunWithSupplements(id: Id = runId) {
        runs.start(RepositoryFixtures.maintenanceStart(runId = id))
        assertEquals(DomainResult.Success(Unit), runs.finish(id, shortResult(), holdUpload = true))
        runs.supplementTracking(id, TrackingSupplement.Gap(listOf(Split(0, 300.0, 115_000, 383.0)), GapSource.DEVICE))
        runs.supplementReport(id, RepositoryFixtures.report())
        writeJudgement(id)
        ReportDetailRepositoryImpl(account.databases).save(detail(id))
    }

    // 004 판정은 JudgementApplier가 run judgement 영역 outbox로 쓴다. 여기서는 같은 outbox 행만 만든다.
    private suspend fun writeJudgement(id: Id) {
        val db = account.db
        val record = runs.observe(id).first()!!
        db.transact {
            outbox.run(db, record, RunSection.JUDGEMENT, 1)
            DomainResult.Success(Unit)
        }
    }

    private fun detail(id: Id) =
        ReportDetail(
            runId = id,
            judgementSkippedReason = JudgementSkippedReason.TOO_SHORT,
            inRangeMs = null,
            judgedMs = null,
            fastOutMs = null,
            slowOutMs = null,
            durationGoalAchieved = null,
            finalizedAt = RunFixtures.START.plusSeconds(125),
            recommendationClosedAt = null,
        )

    private suspend fun sections(id: Id = runId): Set<String> =
        account
            .outbox()
            .filter { it.entityId == id.toString() }
            .map { it.section }
            .toSet()

    private suspend fun isHeld(id: Id = runId): Boolean = (holds.isHeld(id) as DomainResult.Success).value

    @Test
    fun `종료 tracking과 hold 행은 한 트랜잭션이라 hold를 못 쓰면 종료도 되돌린다`() =
        runTest {
            runs.start(RepositoryFixtures.maintenanceStart(runId = runId))
            account.failOn("run_upload_holds")

            val failed = runs.finish(runId, shortResult(), holdUpload = true)

            assertTrue(failed is DomainResult.Failure)
            assertTrue(runs.observe(runId).first()!!.inProgress)
            assertEquals(setOf("start"), sections())
            assertFalse(isHeld())
        }

    @Test
    fun `holdUpload를 주지 않으면 hold 행을 만들지 않는다`() =
        runTest {
            runs.start(RepositoryFixtures.maintenanceStart(runId = runId))
            runs.finish(runId, shortResult())

            assertFalse(isHeld())
        }

    @Test
    fun `hold 중인 run은 START만 보내고 TRACKING·보충 묶음·REPORT·JUDGEMENT는 남긴다`() =
        runTest {
            heldRunWithSupplements()

            coordinator.syncNow()

            assertEquals(listOf(RunSection.START), server.sent.map { it.second })
            assertEquals(setOf("tracking", "report", "judgement"), sections())
            assertTrue(account.outbox().all { it.state == SyncState.PENDING && it.attempts == 0 })
            assertTrue(isHeld())
            // 보낼 것을 기다리는 상태일 뿐 오류가 아니다.
            assertNull(coordinator.observeStatus().first().lastError)
        }

    @Test
    fun `보관이나 화면 이탈로 hold를 풀면 sync를 깨우고 남은 행이 바로 나간다`() =
        runTest {
            heldRunWithSupplements()
            coordinator.syncNow()

            assertEquals(DomainResult.Success(Unit), holds.release(runId))

            assertFalse(isHeld())
            assertEquals(listOf(SyncReason.RUN_FINISHED), wakeups.reasons)
            coordinator.syncNow()
            assertEquals(
                listOf(RunSection.START, RunSection.TRACKING, RunSection.REPORT, RunSection.JUDGEMENT),
                server.sent.map { it.second },
            )
            assertTrue(account.outbox().isEmpty())
            assertEquals(SyncState.SYNCED, runs.observe(runId).first()!!.syncState)
        }

    @Test
    fun `hold가 없는 run을 풀어도 성공이고 sync는 깨우지 않는다`() =
        runTest {
            runs.start(RepositoryFixtures.maintenanceStart(runId = runId))
            runs.finish(runId, shortResult())

            assertEquals(DomainResult.Success(Unit), holds.release(runId))
            assertTrue(wakeups.reasons.isEmpty())
        }

    @Test
    fun `프로세스를 다시 시작하면 ReleaseStaleUploadHolds가 남은 hold를 모두 풀고 sync를 깨운다`() =
        runTest {
            heldRunWithSupplements(runId)
            heldRunWithSupplements(otherRunId)

            val released = ReleaseStaleUploadHolds(holds)()

            assertEquals(DomainResult.Success(2), released)
            assertFalse(isHeld(runId))
            assertFalse(isHeld(otherRunId))
            assertEquals(listOf(SyncReason.RUN_FINISHED), wakeups.reasons)
            coordinator.syncNow()
            assertTrue(account.outbox().isEmpty())
            assertEquals(8, server.sent.size)
        }

    @Test
    fun `남은 hold가 없으면 ReleaseStaleUploadHolds는 sync를 깨우지 않는다`() =
        runTest {
            assertEquals(DomainResult.Success(0), ReleaseStaleUploadHolds(holds)())
            assertTrue(wakeups.reasons.isEmpty())
        }

    @Test
    fun `버리기는 hold·보내지 않은 outbox·run 집계·보조값을 한 번에 지우고 서버 요청은 0건이다`() =
        runTest {
            heldRunWithSupplements()

            val outcome = holds.discard(runId)

            assertEquals(DomainResult.Success(DiscardOutcome.DISCARDED), outcome)
            assertNull(runs.observe(runId).first())
            assertNull(account.db.runDao().getAggregate(runId.toString()))
            assertNull(account.db.runReportDetailDao().get(runId.toString()))
            assertTrue(account.outbox().isEmpty())
            assertFalse(isHeld())
            coordinator.syncNow()
            assertTrue(server.sent.isEmpty())
            assertTrue(wakeups.reasons.isEmpty())
        }

    @Test
    fun `버리기 중 하나라도 실패하면 모두 되돌린다`() =
        runTest {
            heldRunWithSupplements()
            account.failOn("runs", "DELETE")

            val outcome = holds.discard(runId)

            assertTrue(outcome is DomainResult.Failure)
            assertTrue(isHeld())
            assertNotNull(runs.observe(runId).first())
            assertNotNull(account.db.runReportDetailDao().get(runId.toString()))
            assertEquals(setOf("start", "tracking", "report", "judgement"), sections())
        }

    @Test
    fun `종료 tracking이 이미 서버에 ack된 기록은 버리기여도 지우지 않고 보관한다`() =
        runTest {
            runs.start(RepositoryFixtures.maintenanceStart(runId = runId))
            runs.finish(runId, shortResult())
            // hold가 생기기 전에 다른 경로로 종료 tracking까지 보냈다.
            coordinator.syncNow()
            assertEquals(DomainResult.Success(Unit), holds.hold(runId))
            runs.supplementReport(runId, RepositoryFixtures.report())

            val outcome = holds.discard(runId)

            assertEquals(DomainResult.Success(DiscardOutcome.KEPT), outcome)
            assertNotNull(runs.observe(runId).first())
            assertFalse(isHeld())
            assertEquals(setOf("report"), sections())
            assertEquals(listOf(SyncReason.RUN_FINISHED), wakeups.reasons)
        }

    @Test
    fun `hold가 이미 풀린 기록은 버리기여도 지우지 않는다`() =
        runTest {
            heldRunWithSupplements()
            holds.release(runId)

            assertEquals(DomainResult.Success(DiscardOutcome.KEPT), holds.discard(runId))
            assertNotNull(runs.observe(runId).first())
        }

    @Test
    fun `START가 전송 중(SYNCING)이면 버리기여도 지우지 않고 hold만 풀어 보관한다`() =
        runTest {
            runs.start(RepositoryFixtures.maintenanceStart(runId = runId))
            runs.finish(runId, shortResult(), holdUpload = true)
            // START를 보내는 중에 사용자가 버리기를 골랐다.
            var during: DomainResult<DiscardOutcome>? = null
            var syncingDuringDiscard: List<String> = emptyList()
            server.beforeReply = {
                // hold가 풀리면 같은 sync가 남은 행을 이어 보내므로 첫 전송(START)에서만 버리기를 누른다.
                if (during == null) {
                    syncingDuringDiscard = account.outbox().filter { it.state == SyncState.SYNCING }.map { it.section }
                    during = holds.discard(runId)
                }
            }

            coordinator.syncNow()

            // T090 결정 전까지는 서버에 START만 남는 run을 만들지 않도록 보관한다.
            assertEquals(listOf("start"), syncingDuringDiscard)
            assertEquals(DomainResult.Success(DiscardOutcome.KEPT), during)
            assertNotNull(runs.observe(runId).first())
            assertFalse(isHeld())
            assertEquals(listOf(SyncReason.RUN_FINISHED), wakeups.reasons)
            val status = coordinator.observeStatus().first()
            assertNull(status.lastError)
        }

    @Test
    fun `START가 재시도 대기(RETRY)이면 버리기여도 지우지 않고 보관한다`() =
        runTest {
            runs.start(RepositoryFixtures.maintenanceStart(runId = runId))
            runs.finish(runId, shortResult(), holdUpload = true)
            // START 전송이 실패해 재시도를 기다린다. 서버가 받았는지 알 수 없다.
            val dao = account.db.outboxDao()
            val start = dao.listByEntity(runId.toString()).single { it.section == "start" }
            dao.update(start.copy(state = SyncState.RETRY, attempts = 1))

            val outcome = holds.discard(runId)

            assertEquals(DomainResult.Success(DiscardOutcome.KEPT), outcome)
            assertNotNull(runs.observe(runId).first())
            assertFalse(isHeld())
            assertTrue("start" in sections())
            assertEquals(listOf(SyncReason.RUN_FINISHED), wakeups.reasons)
        }

    @Test
    fun `ack 대상 outbox 행과 run 행이 모두 없어도 sync는 실패나 재시도로 빠지지 않는다`() =
        runTest {
            runs.start(RepositoryFixtures.maintenanceStart(runId = runId))
            runs.finish(runId, shortResult(), holdUpload = true)
            server.beforeReply = {
                // 전송 중에 다른 경로로 행과 run이 모두 지워졌다.
                val dao = account.db.outboxDao()
                dao.listAll().forEach { dao.delete(it.mutationId) }
                account.db.runUploadHoldDao().delete(runId.toString())
                account.db.runDao().deleteRun(runId.toString())
            }

            coordinator.syncNow()

            assertTrue(account.outbox().isEmpty())
            val status = coordinator.observeStatus().first()
            assertNull(status.lastError)
            assertEquals(SyncPhase.IDLE, status.phase)
            assertEquals(1, server.sent.size)
        }

    @Test
    fun `observeHeld는 hold 행을 Room에서 다시 읽는다`() =
        runTest {
            heldRunWithSupplements()
            assertTrue(holds.observeHeld(runId).first())

            holds.release(runId)

            assertFalse(holds.observeHeld(runId).first())
        }
}

/** 받은 run mutation을 모두 APPLIED로 돌려주는 서버. 변경분 조회는 빈 페이지다. */
private class HoldServerStub : FoundationApi by unsupported() {
    val sent = mutableListOf<Pair<UUID, RunSection>>()
    var beforeReply: suspend () -> Unit = {}
    private var revision = 0L

    override suspend fun syncRuns(body: RunBatchDto): Response<BatchResultDto> {
        sent += body.items.map { it.runId to it.section }
        beforeReply()
        return Response.success(
            BatchResultDto(
                body.items.map { item ->
                    revision += 1
                    BatchItemResultDto(item.mutationId, item.runId, "APPLIED", revision, item.baseRevision + 1, null, null)
                },
            ),
        )
    }

    override suspend fun listRuns(
        cursor: String?,
        limit: Int?,
    ): Response<RunPageDto> = Response.success(RunPageDto(emptyList(), cursor ?: "0", hasMore = false))
}

private class RecordingSync : SyncCoordinator {
    val reasons = mutableListOf<SyncReason>()

    override fun requestSync(reason: SyncReason) {
        reasons += reason
    }

    override fun observeStatus(): Flow<SyncStatus> = emptyFlow()
}

private fun unsupported(): FoundationApi =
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
