package com.learnrun.core.data.sync

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.entity.OutboxEntity
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.db.entity.SyncCursorEntity
import com.learnrun.core.data.network.FakeFoundationApi
import com.learnrun.core.data.network.FoundationApi
import com.learnrun.core.data.network.dto.BatchItemResultDto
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
import com.learnrun.core.data.records.DistanceMilestoneRepositoryImpl
import com.learnrun.core.data.records.MilestoneApi
import com.learnrun.core.data.records.MilestoneBatchDto
import com.learnrun.core.data.records.MilestoneDto
import com.learnrun.core.data.records.MilestoneOnRunCompleted
import com.learnrun.core.data.records.MilestonePageDto
import com.learnrun.core.data.records.RecordsSyncAdapter
import com.learnrun.core.data.repository.ConsentRepositoryImpl
import com.learnrun.core.data.repository.ProfileRepositoryImpl
import com.learnrun.core.data.repository.RepositoryFixtures
import com.learnrun.core.data.repository.RunCompletionNotifier
import com.learnrun.core.data.repository.RunRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.GoalChangeValue
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.model.run.GapSource
import com.learnrun.core.domain.model.run.Split
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.port.CompletionOrigin
import com.learnrun.core.domain.port.GoalChangeInput
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.SyncPhase
import com.learnrun.core.domain.port.SyncReason
import com.learnrun.core.domain.port.TrackingSupplement
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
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
        consents = account.consents(outbox, clock, ids)
        runs = RunRepositoryImpl(account.databases, outbox, clock, ids, RunCompletionNotifier(), consents)
        profiles = ProfileRepositoryImpl(account.databases, outbox, clock, ids)
    }

    @After
    fun tearDown() = account.close()

    private fun coordinator(
        refresher: SessionRefresher = SessionRefresher { false },
        scope: CoroutineScope = CoroutineScope(SupervisorJob()),
        syncScheduler: SyncScheduler = scheduler,
        registered: Set<RegisteredMutation<*>> = emptySet(),
        afterPassSteps: Set<SyncStep> = emptySet(),
    ) = SyncCoordinatorImpl(
        databases = account.databases,
        api = api,
        sessionRefresher = refresher,
        scheduler = syncScheduler,
        clock = clock,
        scope = scope,
        backoff = SyncBackoff(random = Random(1)),
        registered = registered,
        afterPassSteps = afterPassSteps,
    )

    @Test
    fun `MILESTONE sync step sends after run batch and does not send queued weights through foundation`() =
        runTest {
            finishedRun()
            MilestoneOnRunCompleted(account.databases, clock, ids).apply(
                account.databases.current.value!!,
                runId.toString(),
                CompletionOrigin.LOCAL_FINISH,
            )
            val pending = account.outbox().filter { it.kind == OutboxKind.MILESTONE }
            assertTrue(pending.isNotEmpty())
            val weightId = ids.newId().toString()
            account.db.outboxDao().insert(
                OutboxEntity(
                    weightId,
                    account.userId.toString(),
                    ids.newId().toString(),
                    OutboxKind.WEIGHT,
                    "create",
                    0,
                    1,
                    "{}",
                    SyncState.PENDING,
                    0,
                    null,
                    null,
                ),
            )
            val sent = mutableListOf<UUID>()
            val serverRows = mutableListOf<MilestoneDto>()
            val milestoneApi =
                object : MilestoneApi {
                    override suspend fun sync(body: MilestoneBatchDto): Response<BatchResultDto> {
                        assertTrue("syncRuns" in api.calls)
                        assertEquals(0, account.db.outboxDao().countByKind(OutboxKind.RUN))
                        val item = body.items.single()
                        sent += item.mutationId
                        val create = item.create!!
                        serverRows +=
                            MilestoneDto(
                                create.id,
                                create.targetKey,
                                create.catalogVersion,
                                create.runId,
                                create.cumulativeBeforeMeters,
                                create.cumulativeAfterMeters,
                                create.reachedAt,
                                null,
                                1,
                                clock.now(),
                            )
                        return Response.success(
                            BatchResultDto(
                                listOf(
                                    BatchItemResultDto(item.mutationId, create.id, "APPLIED", 1, null, clock.now(), null),
                                ),
                            ),
                        )
                    }

                    override suspend fun list(
                        cursor: String?,
                        limit: Int,
                    ): Response<MilestonePageDto> = Response.success(MilestonePageDto(serverRows.toList(), "done", false))
                }
            coordinator(afterPassSteps = setOf(RecordsSyncAdapter(account.databases, milestoneApi, clock, scheduler))).syncNow()
            assertEquals(pending.map { UUID.fromString(it.mutationId) }, sent)
            assertEquals(listOf(weightId), account.outbox().map { it.mutationId })
        }

    @Test
    fun `MILESTONE completion after adapter returns retains follow-up and delivers run before milestone`() =
        runTest { milestoneCommittedAfterAdapter(celebration = false) }

    @Test
    fun `MILESTONE first celebration after adapter returns retains follow-up and duplicate does not schedule`() =
        runTest { milestoneCommittedAfterAdapter(celebration = true) }

    private suspend fun milestoneCommittedAfterAdapter(celebration: Boolean) =
        coroutineScope {
            // 실행 중인 immediate KEEP는 흡수되지만 양수 지연의 retry 작업은 따로 남는다.
            val retained = mutableListOf<Id>()
            var running = true
            val keepingScheduler =
                object : SyncScheduler {
                    override fun enqueue(
                        userId: Id,
                        delay: Duration,
                    ) {
                        if (!delay.isZero || !running) retained += userId
                    }

                    override fun cancel(userId: Id) = Unit
                }
            val producer = MilestoneOnRunCompleted(account.databases, clock, ids, keepingScheduler)
            val repository = DistanceMilestoneRepositoryImpl(account.databases, clock, ids, scheduler = keepingScheduler)
            val opened = account.databases.current.value!!
            if (celebration) {
                finishedRun()
                producer.apply(opened, runId.toString(), CompletionOrigin.LOCAL_FINISH)
                retained.clear()
            }
            val serverRows = mutableListOf<MilestoneDto>()
            val sentActions = mutableListOf<String>()
            val milestoneApi =
                object : MilestoneApi {
                    override suspend fun sync(body: MilestoneBatchDto): Response<BatchResultDto> {
                        assertTrue("syncRuns" in api.calls)
                        assertEquals(0, account.db.outboxDao().countByKind(OutboxKind.RUN))
                        val item = body.items.single()
                        sentActions += item.action
                        val row =
                            item.create?.let {
                                MilestoneDto(
                                    it.id,
                                    it.targetKey,
                                    it.catalogVersion,
                                    it.runId,
                                    it.cumulativeBeforeMeters,
                                    it.cumulativeAfterMeters,
                                    it.reachedAt,
                                    null,
                                    1,
                                    clock.now(),
                                ).also(serverRows::add)
                            } ?: serverRows.single { it.targetKey == item.targetKey }.let {
                                it
                                    .copy(celebratedAt = it.celebratedAt ?: item.celebratedAt, revision = it.revision + 1)
                                    .also { updated -> serverRows[serverRows.indexOf(it)] = updated }
                            }
                        return Response.success(
                            BatchResultDto(
                                listOf(BatchItemResultDto(item.mutationId, row.id, "APPLIED", row.revision, null, clock.now(), null)),
                            ),
                        )
                    }

                    override suspend fun list(
                        cursor: String?,
                        limit: Int,
                    ): Response<MilestonePageDto> = Response.success(MilestonePageDto(serverRows.toList(), "done", false))
                }
            val adapterReturned = CompletableDeferred<Unit>()
            val continuePass = CompletableDeferred<Unit>()
            val adapter = RecordsSyncAdapter(account.databases, milestoneApi, clock, keepingScheduler)
            val following =
                object : SyncStep {
                    override suspend fun run(
                        db: LearnRunDatabase,
                        userId: Id,
                    ) {
                        adapterReturned.complete(Unit)
                        continuePass.await()
                    }
                }
            val coordinator = coordinator(syncScheduler = keepingScheduler, afterPassSteps = linkedSetOf(adapter, following))
            val pass = launch { coordinator.syncNow() }
            adapterReturned.await()
            assertTrue(account.outbox().isEmpty())
            if (celebration) {
                val key = serverRows.first().targetKey
                assertEquals(DomainResult.Success(Unit), repository.markCelebrated(runId, key))
                val scheduledOnce = retained.toList()
                assertEquals(listOf(account.userId), scheduledOnce)
                repository.markCelebrated(runId, key)
                assertEquals(scheduledOnce, retained)
            } else {
                finishedRun()
                producer.apply(opened, runId.toString(), CompletionOrigin.LOCAL_FINISH)
                assertEquals(listOf(account.userId), retained)
                producer.apply(opened, runId.toString(), CompletionOrigin.LOCAL_FINISH)
                assertEquals(listOf(account.userId), retained)
            }
            assertTrue(account.outbox().any { it.kind == OutboxKind.MILESTONE && it.state == SyncState.PENDING })
            continuePass.complete(Unit)
            pass.join()
            running = false
            assertEquals(listOf(account.userId), retained)
            coordinator.syncFor(retained.removeAt(0))
            assertTrue(account.outbox().isEmpty())
            assertTrue(sentActions.contains(if (celebration) "MARK_CELEBRATED" else "CREATE"))
            if (celebration) assertTrue(serverRows.any { it.celebratedAt != null })
        }

    @Test
    fun `WEIGHT late manual and HC producers retain followup through real coordinator`() =
        runTest {
            for (healthConnect in listOf(false, true)) {
                coroutineScope {
                    var running = true
                    val retained = mutableListOf<Id>()
                    val keepingScheduler =
                        object : SyncScheduler {
                            override fun enqueue(
                                userId: Id,
                                delay: Duration,
                            ) {
                                if (!delay.isZero || !running) retained += userId
                            }

                            override fun cancel(userId: Id) = Unit
                        }
                    val weights =
                        com.learnrun.core.data.records.WeightRecordRepositoryImpl(
                            account.databases,
                            OutboxWriter(ids),
                            clock,
                            ids,
                            keepingScheduler,
                        )
                    val weightApi =
                        com.learnrun.core.data.records
                            .FakeWeightApi(account.databases, clock)
                    val delegate =
                        com.learnrun.core.data.records.WeightRecordsSync(
                            account.databases,
                            weightApi,
                            clock,
                            keepingScheduler,
                            com.learnrun.core.data.records
                                .WeightCurrentProfileUpdater(OutboxWriter(ids)),
                        )
                    val milestones =
                        object : MilestoneApi {
                            override suspend fun sync(body: MilestoneBatchDto): Response<BatchResultDto> = error("no milestones")

                            override suspend fun list(
                                cursor: String?,
                                limit: Int,
                            ): Response<MilestonePageDto> = Response.success(MilestonePageDto(emptyList(), "0", false))
                        }
                    val returned = CompletableDeferred<Unit>()
                    val continuePass = CompletableDeferred<Unit>()
                    val following =
                        object : SyncStep {
                            override suspend fun run(
                                db: LearnRunDatabase,
                                userId: Id,
                            ) {
                                returned.complete(Unit)
                                continuePass.await()
                            }
                        }
                    val adapter = RecordsSyncAdapter(account.databases, milestones, clock, keepingScheduler, delegate)
                    val coordinator = coordinator(syncScheduler = keepingScheduler, afterPassSteps = linkedSetOf(adapter, following))
                    val pass = launch { coordinator.syncNow() }
                    returned.await()
                    val hc =
                        com.learnrun.core.domain.records
                            .HealthConnectWeight("late-hc", clock.now(), null, 70.123)
                    if (healthConnect) {
                        weights.upsertFromHealthConnect(listOf(hc))
                    } else {
                        weights.addManual(
                            com.learnrun.core.domain.records
                                .ManualWeightInput(clock.now(), clock.zoneId(), 70.2),
                            com.learnrun.core.domain.records.WeightEntryPoint.RECORDS,
                        )
                    }
                    assertTrue(retained.isNotEmpty())
                    assertTrue(account.outbox().any { it.kind == OutboxKind.WEIGHT })
                    val scheduled = retained.toList()
                    if (healthConnect) {
                        weights.upsertFromHealthConnect(listOf(hc))
                        assertEquals(scheduled, retained)
                    }
                    continuePass.complete(Unit)
                    pass.join()
                    running = false
                    coordinator.syncFor(retained.first())
                    assertTrue(account.outbox().none { it.kind == OutboxKind.WEIGHT || it.kind == OutboxKind.PROFILE })
                    assertTrue(weights.observeAll().first().all { it.syncState == SyncState.SYNCED })
                }
            }
        }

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

            clock.advance(Duration.ofHours(2))
            coordinator().syncNow()

            assertTrue(account.outbox().isEmpty())
            assertEquals(SyncState.SYNCED, storedRun().syncState)
        }

    @Test
    fun `기록 초기화 이전 변경이라 서버가 DATA_RESET_STALE로 거절하면 다시 보내지 않고 outbox 행을 버린다`() =
        runTest {
            finishedRun()
            assertTrue(account.outbox().isNotEmpty())
            fake.failNext(FakeFoundationApi.Endpoint.SYNC_RUNS, FakeFoundationApi.Failure.Http(409, "DATA_RESET_STALE"))

            coordinator().syncNow()

            assertTrue(account.outbox().none { it.kind == OutboxKind.RUN })
            assertNull(fake.storedRun(runId.value))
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
            // 전송 중에 같은 tracking 영역이 다시 바뀐다. 남은 행을 다시 보내는 두 번째 전송은 실패시켜 남긴다.
            var calls = 0
            api.beforeSyncRuns = {
                if (calls++ == 0) {
                    runs.supplementTracking(runId, TrackingSupplement.Gap(listOf(Split(0, 1000.0, 370_000, 370.0)), GapSource.DEM))
                } else {
                    fake.failNext(FakeFoundationApi.Endpoint.SYNC_RUNS, FakeFoundationApi.Failure.Timeout)
                }
            }

            coordinator().syncNow()

            assertTrue(storedRun().syncState != SyncState.SYNCED)
            val left = account.outbox()
            assertTrue(left.isNotEmpty())
            assertTrue(left.all { it.entityId == runId.toString() })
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

    // 리뷰 1: backoff·Retry-After

    @Test
    fun `backoff가 남은 RETRY 행은 자동 트리거로 다시 보내지 않는다`() =
        runTest {
            finishedRun()
            fake.failNext(
                FakeFoundationApi.Endpoint.SYNC_RUNS,
                FakeFoundationApi.Failure.Http(503, "UNAVAILABLE", retryAfter = Duration.ofSeconds(600)),
            )
            val coordinator = coordinator()
            coordinator.syncNow()
            api.calls.clear()
            // backoff 중에 새 변경이 생겨도 보내지 않는다.
            profiles.patch(ProfilePatch(weeklyFrequency = Patch.Set(3)))

            coordinator.syncNow(SyncReason.APP_FOREGROUND)
            coordinator.syncNow(SyncReason.CONNECTIVITY_RESTORED)
            coordinator.syncFor(account.userId)

            assertTrue(api.calls.isEmpty())
            assertEquals(SyncPhase.RETRY_SCHEDULED, coordinator.observeStatus().first().phase)
            // 사용자 재시도도 서버 Retry-After는 지킨다.
            coordinator.syncNow(SyncReason.MANUAL)
            assertTrue(api.calls.isEmpty())

            clock.advance(Duration.ofSeconds(601))
            coordinator.syncNow()

            assertEquals(listOf("patchProfile", "syncRuns"), api.calls)
            assertTrue(account.outbox().isEmpty())
        }

    @Test
    fun `사용자 재시도는 네트워크 오류 backoff만 건너뛴다`() =
        runTest {
            finishedRun()
            fake.failNext(FakeFoundationApi.Endpoint.SYNC_RUNS, FakeFoundationApi.Failure.Timeout)
            val coordinator = coordinator()
            coordinator.syncNow()
            api.calls.clear()

            coordinator.syncNow()
            assertTrue(api.calls.isEmpty())

            coordinator.syncNow(SyncReason.MANUAL)

            assertEquals(listOf("syncRuns"), api.calls)
            assertTrue(account.outbox().isEmpty())
        }

    // SC-006: 연결 복구 뒤 5분 안에 반영

    @Test
    fun `연결 복구 트리거는 쌓인 네트워크 오류 backoff를 기다리지 않고 바로 보낸다`() =
        runTest {
            finishedRun()
            // 오프라인이 길어 즉시 전송이 여러 번 실패한 상태.
            val dao = account.db.outboxDao()
            dao.listAll().forEach {
                dao.updateState(it.mutationId, SyncState.RETRY, 12, clock.now().plus(Duration.ofHours(1)), "RETRY:OFFLINE")
            }
            val coordinator = coordinator()

            coordinator.syncNow(SyncReason.APP_FOREGROUND)
            assertTrue(api.calls.isEmpty())

            coordinator.syncNow(SyncReason.CONNECTIVITY_RESTORED)

            assertEquals(listOf("syncRuns"), api.calls)
            assertTrue(account.outbox().isEmpty())
            assertEquals(SyncState.SYNCED, storedRun().syncState)
        }

    @Test
    fun `429 Retry-After는 연결 복구 트리거에도 지킨다`() =
        runTest {
            finishedRun()
            fake.failNext(
                FakeFoundationApi.Endpoint.SYNC_RUNS,
                FakeFoundationApi.Failure.Http(429, "RATE_LIMITED", retryAfter = Duration.ofSeconds(300)),
            )
            val coordinator = coordinator()
            coordinator.syncNow()
            api.calls.clear()

            coordinator.syncNow(SyncReason.CONNECTIVITY_RESTORED)
            assertTrue(api.calls.isEmpty())

            clock.advance(Duration.ofSeconds(301))
            coordinator.syncNow(SyncReason.CONNECTIVITY_RESTORED)

            assertEquals(listOf("syncRuns"), api.calls)
            assertTrue(account.outbox().isEmpty())
        }

    @Test
    fun `연결된 상태에서 Timeout이 반복돼도 지연 없이 다시 보내지 않고 대기는 SC-006 안으로 묶는다`() =
        runTest {
            finishedRun()
            val coordinator = coordinator()
            repeat(12) { attempt ->
                fake.failNext(FakeFoundationApi.Endpoint.SYNC_RUNS, FakeFoundationApi.Failure.Timeout)
                scheduler.delays.clear()
                api.calls.clear()

                coordinator.syncNow(SyncReason.APP_FOREGROUND)
                assertEquals(listOf("syncRuns"), api.calls)
                val rows = account.outbox()
                assertTrue(rows.all { it.state == SyncState.RETRY && it.attempts == attempt + 1 })
                val wait = Duration.between(clock.now(), rows.maxOf { it.nextAttemptAt!! })
                assertTrue("대기 $wait", wait >= Duration.ofSeconds(15) && wait <= SyncBackoff.OFFLINE_MAX)
                assertTrue(scheduler.delays.last() >= Duration.ofSeconds(15))

                // 대기가 남아 있으면 자동 트리거(예약 작업 재실행 등)는 보내지 않는다.
                api.calls.clear()
                coordinator.syncNow(SyncReason.APP_FOREGROUND)
                coordinator.syncFor(account.userId)
                assertTrue(api.calls.isEmpty())

                clock.advance(wait)
            }
        }

    @Test
    fun `Retry-After는 초와 HTTP date를 모두 읽는다`() {
        // HTTP date는 초 단위다.
        val now = clock.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS)
        assertEquals(Duration.ofSeconds(120), retryAfterOf("120", now))
        val date =
            java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME
                .format(now.plusSeconds(300).atZone(java.time.ZoneOffset.UTC))
        assertEquals(Duration.ofSeconds(300), retryAfterOf(date, now))
        assertEquals(Duration.ZERO, retryAfterOf("Mon, 01 Jan 2001 00:00:00 GMT", now))
        assertNull(retryAfterOf("soon", now))
        assertNull(retryAfterOf(null, now))
    }

    // 리뷰 3: 전송 중 쌓인 변경

    @Test
    fun `전송 중에 쌓인 변경도 같은 전송에서 보낸다`() =
        runTest {
            finishedRun()
            api.beforeSyncRuns = {
                api.beforeSyncRuns = null
                profiles.patch(ProfilePatch(weeklyFrequency = Patch.Set(3)))
            }
            val coordinator = coordinator()

            coordinator.syncNow()

            assertEquals(listOf("syncRuns", "patchProfile"), api.calls)
            assertTrue(account.outbox().isEmpty())
            assertEquals(SyncPhase.IDLE, coordinator.observeStatus().first().phase)
        }

    @Test
    fun `변경이 끝없이 쌓이면 정해진 횟수만 돌고 다시 예약한다`() =
        runTest {
            var n = 0
            profiles.patch(ProfilePatch(nickname = Patch.Set("러너${n++}")))
            api.beforePatchProfile = { profiles.patch(ProfilePatch(nickname = Patch.Set("러너${n++}"))) }
            scheduler.delays.clear()

            coordinator().syncNow()

            assertEquals(SyncCoordinatorImpl.MAX_ROUNDS, api.calls.count { it == "patchProfile" })
            assertEquals(1, account.outbox().size)
            assertEquals(Duration.ZERO, scheduler.delays.last())
        }

    // T152: 다른 spec이 등록한 mutation 종류

    @Test
    fun `선행 기록을 기다리는 등록 mutation은 시도 횟수를 올리지 않고 나중에 전송한다`() =
        runTest {
            val waiting = FakeRegistered("waiting", SyncOrderAnchor.Kind(OutboxKind.RUN), api.calls, ready = false)
            OutboxWriter(ids).registered(account.db, account.userId, runId, waiting.type) { "$it" }
            finishedRun()
            val sync = coordinator(registered = setOf(waiting))
            sync.syncNow()
            assertEquals(listOf("syncRuns"), api.calls)
            assertEquals(0, account.outbox().single().attempts)
            assertEquals(SyncState.PENDING, account.outbox().single().state)
            waiting.ready = true
            sync.syncNow()
            assertEquals(listOf("syncRuns", "waiting"), api.calls)
            assertTrue(account.outbox().isEmpty())
        }

    @Test
    fun `run 뒤 반응은 batch가 성공한 뒤 보내고 준비 중 응답은 그 행만 늦춘다`() =
        runTest {
            val reaction =
                FakeRegistered(
                    "feedback-reaction",
                    SyncOrderAnchor.Kind(OutboxKind.RUN),
                    api.calls,
                    status = 409,
                    errorCode = "FEEDBACK_NOT_READY",
                    deferred = setOf("FEEDBACK_NOT_READY"),
                )
            OutboxWriter(ids).registered(account.db, account.userId, runId, reaction.type) { id -> "$id" }
            finishedRun()
            val sync = coordinator(registered = setOf(reaction))

            sync.syncNow()

            assertEquals(listOf("syncRuns", "feedback-reaction"), api.calls)
            val row = account.outbox().single()
            assertEquals(SyncState.PENDING, row.state)
            assertEquals("DEFERRED:FEEDBACK_NOT_READY", row.lastError)
            assertEquals(1, row.attempts)
            assertTrue(row.nextAttemptAt!!.isAfter(clock.now()))
            assertEquals(0, account.db.outboxDao().countByKind(OutboxKind.RUN))
            // 계정 전체 대기(RETRY)가 아니라 동기화 상태도 재시도 예약이 아니다.
            assertTrue(sync.observeStatus().first().phase != SyncPhase.RETRY_SCHEDULED)

            // 시각이 되기 전에는 그 행만 건너뛴다.
            sync.syncNow()
            assertEquals(listOf("syncRuns", "feedback-reaction"), api.calls)
        }

    @Test
    fun `늦춘 반응 행은 다음 기록 전송을 막지 않는다`() =
        runTest {
            val reaction =
                FakeRegistered(
                    "feedback-reaction",
                    SyncOrderAnchor.Kind(OutboxKind.RUN),
                    api.calls,
                    status = 409,
                    errorCode = "FEEDBACK_NOT_READY",
                    deferred = setOf("FEEDBACK_NOT_READY"),
                )
            OutboxWriter(ids).registered(account.db, account.userId, runId, reaction.type) { id -> "$id" }
            finishedRun()
            val sync = coordinator(registered = setOf(reaction))
            sync.syncNow()
            api.calls.clear()

            profiles.patch(ProfilePatch(weeklyFrequency = Patch.Set(3)))
            sync.syncNow()

            assertEquals(listOf("patchProfile"), api.calls)
            assertEquals(listOf("feedback-reaction"), account.outbox().map { it.section })
        }

    @Test
    fun `준비 중 응답이 정한 횟수를 넘으면 반응 행을 버린다`() =
        runTest {
            val reaction =
                FakeRegistered(
                    "feedback-reaction",
                    SyncOrderAnchor.Kind(OutboxKind.RUN),
                    api.calls,
                    status = 409,
                    errorCode = "FEEDBACK_NOT_READY",
                    deferred = setOf("FEEDBACK_NOT_READY"),
                )
            OutboxWriter(ids).registered(account.db, account.userId, runId, reaction.type) { id -> "$id" }
            finishedRun()
            val sync = coordinator(registered = setOf(reaction))

            repeat(RegisteredMutation.DEFAULT_MAX_DEFERRED_ATTEMPTS) {
                sync.syncNow()
                clock.advance(Duration.ofHours(2))
            }

            assertEquals(RegisteredMutation.DEFAULT_MAX_DEFERRED_ATTEMPTS, api.calls.count { it == "feedback-reaction" })
            assertTrue(account.outbox().isEmpty())
        }

    @Test
    fun `더 보낼 필요가 없는 등록 행은 보내지 않고 지운다`() =
        runTest {
            val reaction = FakeRegistered("feedback-reaction", SyncOrderAnchor.Kind(OutboxKind.RUN), api.calls, obsolete = true)
            OutboxWriter(ids).registered(account.db, account.userId, runId, reaction.type) { id -> "$id" }
            finishedRun()

            coordinator(registered = setOf(reaction)).syncNow()

            assertEquals(listOf("syncRuns"), api.calls)
            assertTrue(account.outbox().isEmpty())
        }

    @Test
    fun `같은 run에 등록 종류 행이 남아도 run 영역이 모두 반영되면 SYNCED다`() =
        runTest {
            val reaction = FakeRegistered("feedback-reaction", SyncOrderAnchor.Kind(OutboxKind.RUN), api.calls, ready = false)
            OutboxWriter(ids).registered(account.db, account.userId, runId, reaction.type) { id -> "$id" }
            finishedRun()

            coordinator(registered = setOf(reaction)).syncNow()

            assertEquals(
                SyncState.SYNCED,
                account.db
                    .runDao()
                    .getRun(runId.toString())!!
                    .syncState,
            )
            assertEquals(listOf("feedback-reaction"), account.outbox().map { it.section })
        }

    @Test
    fun `등록 종류 행 때문에 PENDING에 묶였던 run은 다음 전송에서 SYNCED로 되돌린다`() =
        runTest {
            val reaction = FakeRegistered("feedback-reaction", SyncOrderAnchor.Kind(OutboxKind.RUN), api.calls, ready = false)
            finishedRun()
            val sync = coordinator(registered = setOf(reaction))
            sync.syncNow()
            // 이전 버전이 남긴 상태: run 영역은 모두 ack됐는데 반응 행 때문에 PENDING.
            OutboxWriter(ids).registered(account.db, account.userId, runId, reaction.type) { id -> "$id" }
            account.db.runDao().updateSyncState(runId.toString(), SyncState.PENDING)

            sync.syncNow()

            assertEquals(
                SyncState.SYNCED,
                account.db
                    .runDao()
                    .getRun(runId.toString())!!
                    .syncState,
            )
        }

    @Test
    fun `run 전송이 실패하면 뒤의 반응을 먼저 보내지 않는다`() =
        runTest {
            val reaction = FakeRegistered("feedback-reaction", SyncOrderAnchor.Kind(OutboxKind.RUN), api.calls)
            OutboxWriter(ids).registered(account.db, account.userId, runId, reaction.type) { id -> "$id" }
            finishedRun()
            fake.failNext(FakeFoundationApi.Endpoint.SYNC_RUNS, FakeFoundationApi.Failure.Timeout)

            coordinator(registered = setOf(reaction)).syncNow()

            assertEquals(listOf("syncRuns"), api.calls)
            assertTrue(reaction.acked.isEmpty())
        }

    @Test
    fun `등록한 종류는 지정한 종류 바로 뒤에 보낸다`() =
        runTest {
            val afterConsent = FakeRegistered("fake-after-consent", SyncOrderAnchor.Kind(OutboxKind.CONSENT), api.calls)
            val afterProfile = FakeRegistered("fake-after-profile", SyncOrderAnchor.Kind(OutboxKind.PROFILE), api.calls)
            val chained = FakeRegistered("fake-chained", SyncOrderAnchor.Registered("fake-after-profile"), api.calls)
            // 등록한 종류 행부터 넣어 넣은 순서가 아니라 등록 순서로 보내는지 본다.
            val outbox = OutboxWriter(ids)
            listOf(chained, afterProfile, afterConsent).forEach {
                outbox.registered(account.db, account.userId, account.userId, it.type) { id -> "$id" }
            }
            finishedRun()
            profiles.patch(ProfilePatch(weeklyFrequency = Patch.Set(3)))
            profiles.reserveChange(GoalChangeInput(GoalChangeValue.WeeklyFrequency(4)))
            consents.record(ConsentKind.TRAINING, "v1")

            coordinator(registered = setOf(chained, afterProfile, afterConsent)).syncNow()

            assertEquals(
                listOf(
                    "recordConsent",
                    "fake-after-consent",
                    "patchProfile",
                    "fake-after-profile",
                    "fake-chained",
                    "syncFoundation",
                    "syncRuns",
                ),
                api.calls,
            )
            assertTrue(account.outbox().isEmpty())
            assertEquals(1, afterProfile.acked.size)
        }

    @Test
    fun `등록한 종류도 실패하면 공통 규칙으로 남기고 뒤 순서를 막는다`() =
        runTest {
            val failing = FakeRegistered("fake-after-profile", SyncOrderAnchor.Kind(OutboxKind.PROFILE), api.calls, status = 503)
            OutboxWriter(ids).registered(account.db, account.userId, account.userId, failing.type) { id -> "$id" }
            profiles.patch(ProfilePatch(weeklyFrequency = Patch.Set(3)))
            profiles.reserveChange(GoalChangeInput(GoalChangeValue.WeeklyFrequency(4)))

            coordinator(registered = setOf(failing)).syncNow()

            assertEquals(listOf("patchProfile", "fake-after-profile"), api.calls)
            val row = account.outbox().single { it.kind == OutboxKind.REGISTERED }
            assertEquals(SyncState.RETRY, row.state)
            assertTrue(failing.acked.isEmpty())
        }

    @Test
    fun `등록한 종류의 prepare가 어떤 예외를 던져도 그 행만 격리하고 뒤 순서를 보낸다`() =
        runTest {
            val broken =
                FakeRegistered(
                    "fake-after-profile",
                    SyncOrderAnchor.Kind(OutboxKind.PROFILE),
                    api.calls,
                    prepareError = IllegalStateException("db read failed"),
                )
            OutboxWriter(ids).registered(account.db, account.userId, account.userId, broken.type) { id -> "$id" }
            profiles.patch(ProfilePatch(weeklyFrequency = Patch.Set(3)))
            profiles.reserveChange(GoalChangeInput(GoalChangeValue.WeeklyFrequency(4)))

            coordinator(registered = setOf(broken)).syncNow()

            assertEquals(listOf("patchProfile", "syncFoundation"), api.calls)
            val row = account.outbox().single { it.kind == OutboxKind.REGISTERED }
            assertEquals(SyncState.CONFLICT, row.state)
        }

    @Test(expected = IllegalArgumentException::class)
    fun `없는 종류 뒤에 등록하면 만들 때 거절한다`() {
        coordinator(registered = setOf(FakeRegistered("fake", SyncOrderAnchor.Registered("missing"), mutableListOf())))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `같은 종류 이름을 두 번 등록하면 거절한다`() {
        val anchor = SyncOrderAnchor.Kind(OutboxKind.PROFILE)
        coordinator(registered = setOf(FakeRegistered("fake", anchor, mutableListOf()), FakeRegistered("fake", anchor, mutableListOf())))
    }

    // 리뷰 4: 예외 격리

    @Test
    fun `payload가 깨진 행은 그 행만 격리하고 다음 행을 보낸다`() =
        runTest {
            profiles.patch(ProfilePatch(weeklyFrequency = Patch.Set(3)))
            finishedRun()
            val dao = account.db.outboxDao()
            val profile = dao.listAll().single { it.kind == OutboxKind.PROFILE }
            dao.update(profile.copy(payload = "{broken"))
            val tracking = dao.listAll().single { it.section == "tracking" }
            dao.update(tracking.copy(payload = "{broken"))
            val coordinator = coordinator()

            coordinator.syncNow()

            val left = account.outbox()
            assertEquals(setOf(profile.mutationId, tracking.mutationId), left.map { it.mutationId }.toSet())
            assertTrue(left.all { it.state == SyncState.CONFLICT && it.lastError == "REJECTED:LOCAL_INVALID_ROW" })
            assertTrue(fake.storedRun(runId.value) != null)
            assertEquals(SyncState.CONFLICT, storedRun().syncState)
            assertEquals(SyncPhase.ACTION_REQUIRED, coordinator.observeStatus().first().phase)
        }

    @Test
    fun `예상 못 한 예외가 나도 전송을 끝내고 SYNCING을 남기지 않는다`() =
        runTest {
            finishedRun()
            fake.expireSession()
            val coordinator = coordinator(SessionRefresher { throw IllegalStateException("boom") })

            coordinator.syncNow()

            assertTrue(account.outbox().all { it.state == SyncState.PENDING })
            assertEquals(SyncState.PENDING, storedRun().syncState)
            val status = coordinator.observeStatus().first()
            assertTrue(status.phase != SyncPhase.SYNCING)
            assertEquals(DomainError.Unavailable(), status.lastError)
        }

    @Test
    fun `requestSync에서 난 예외는 scope 밖으로 새지 않는다`() =
        runTest {
            finishedRun()
            fake.failNext(FakeFoundationApi.Endpoint.SYNC_RUNS, FakeFoundationApi.Failure.Http(503, "UNAVAILABLE"))
            val escaped = mutableListOf<Throwable>()
            val job = SupervisorJob()
            val scope = CoroutineScope(job + CoroutineExceptionHandler { _, e -> escaped += e })
            // WorkManager 초기화 전처럼 지연 예약이 실패한다.
            val throwing =
                object : SyncScheduler {
                    override fun enqueue(
                        userId: Id,
                        delay: Duration,
                    ) {
                        if (!delay.isZero) throw IllegalStateException("WorkManager is not initialized")
                    }

                    override fun cancel(userId: Id) = Unit
                }
            val coordinator = coordinator(scope = scope, syncScheduler = throwing)

            coordinator.requestSync(SyncReason.APP_FOREGROUND)
            job.children.forEach { it.join() }

            assertTrue(escaped.isEmpty())
            assertEquals(SyncPhase.RETRY_SCHEDULED, coordinator.observeStatus().first().phase)
        }

    // 리뷰 5: 동의 id 교체

    @Test
    fun `동의 ack로 id가 바뀌면 아직 안 보낸 run start의 동의 id도 바꾼다`() =
        runTest {
            val local = consents.record(ConsentKind.AI_FEEDBACK, "v1").getOrNull()!!
            startRunWithConsent(local.id)

            coordinator().syncNow()

            val serverId =
                account.db
                    .consentRecordDao()
                    .listByKind(account.userId.toString(), ConsentKind.AI_FEEDBACK)
                    .single()
                    .id
            assertTrue(serverId != local.id.toString())
            assertEquals(
                serverId,
                account.db
                    .runDao()
                    .getRun(runId.toString())!!
                    .start.aiConsentId,
            )
            assertEquals(
                serverId,
                fake
                    .storedRun(runId.value)!!
                    .start.aiConsentId
                    .toString(),
            )
        }

    @Test
    fun `이미 서버로 보낸 run start는 동의 id를 바꾸지 않는다`() =
        runTest {
            val local = consents.record(ConsentKind.AI_FEEDBACK, "v1").getOrNull()!!
            startRunWithConsent(local.id)
            // start를 한 번 보냈지만 ack를 못 받은 상태(서버가 이미 반영했을 수 있다).
            val dao = account.db.outboxDao()
            val start = dao.listAll().single { it.section == "start" }
            dao.updateState(start.mutationId, SyncState.PENDING, 1, null, "RETRY:OFFLINE")

            coordinator().syncNow()

            assertEquals(
                local.id.toString(),
                account.db
                    .runDao()
                    .getRun(runId.toString())!!
                    .start.aiConsentId,
            )
            assertEquals(local.id.value, fake.storedRun(runId.value)!!.start.aiConsentId)
        }

    private suspend fun startRunWithConsent(consentId: Id) {
        val request = RepositoryFixtures.maintenanceStart(runId = runId)
        runs.start(request.copy(startSnapshot = request.startSnapshot!!.copy(aiConsentId = consentId)))
    }

    // 리뷰 6: 403 계정 차단

    @Test
    fun `403 계정 차단이면 전송을 멈추고 자동으로 다시 보내지 않는다`() =
        runTest {
            finishedRun()
            fake.failNext(FakeFoundationApi.Endpoint.SYNC_RUNS, FakeFoundationApi.Failure.Http(403, "ACCOUNT_BLOCKED"))
            val coordinator = coordinator()
            scheduler.delays.clear()

            coordinator.syncNow()

            assertTrue(
                account.outbox().all { it.state == SyncState.PENDING && it.attempts == 0 && it.lastError == "BLOCKED:ACCOUNT_BLOCKED" },
            )
            assertTrue(scheduler.delays.none { it > Duration.ZERO })
            assertEquals(SyncPhase.ACCOUNT_BLOCKED, coordinator.observeStatus().first().phase)

            api.calls.clear()
            coordinator.syncNow(SyncReason.APP_FOREGROUND)
            coordinator().syncNow(SyncReason.CONNECTIVITY_RESTORED)
            assertTrue(api.calls.isEmpty())
            assertEquals(SyncPhase.ACCOUNT_BLOCKED, coordinator.observeStatus().first().phase)

            // 다시 로그인하면(차단이 풀린 계정) 다시 보낸다.
            coordinator.syncNow(SyncReason.LOGIN)
            assertEquals(listOf("syncRuns"), api.calls)
            assertTrue(account.outbox().isEmpty())
        }
}

/** 호출 순서를 남기고 전송 중 끼어들 동작을 넣을 수 있는 FakeFoundationApi 래퍼. */
private class RecordingApi(
    private val delegate: FakeFoundationApi,
) : FoundationApi by delegate {
    val calls = mutableListOf<String>()
    var beforeSyncRuns: (suspend () -> Unit)? = null
    var hideRunChanges = false
    var beforePatchProfile: (suspend () -> Unit)? = null

    override suspend fun recordConsent(body: ConsentCreateDto): Response<ConsentRecordDto> {
        calls += "recordConsent"
        return delegate.recordConsent(body)
    }

    override suspend fun patchProfile(body: ProfilePatchDto): Response<ProfileViewDto> {
        calls += "patchProfile"
        beforePatchProfile?.invoke()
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

/** 받은 payload를 그대로 응답으로 돌려주는 가짜 등록 종류. [status]가 있으면 그 상태 코드로 실패하고, [prepareError]가 있으면 prepare에서 던진다. */
private class FakeRegistered(
    override val type: String,
    override val after: SyncOrderAnchor,
    private val calls: MutableList<String>,
    private val status: Int? = null,
    private val prepareError: Exception? = null,
    private val errorCode: String? = null,
    var ready: Boolean = true,
    private val deferred: Set<String> = emptySet(),
    private val obsolete: Boolean = false,
) : RegisteredMutation<String>() {
    val acked = mutableListOf<String>()

    override val deferredErrorCodes: Set<String> = deferred

    override suspend fun isObsolete(
        db: LearnRunDatabase,
        userId: Id,
        row: OutboxEntity,
    ): Boolean = obsolete

    override suspend fun isReady(
        db: LearnRunDatabase,
        userId: Id,
        row: OutboxEntity,
    ): Boolean = ready

    override suspend fun prepare(
        db: LearnRunDatabase,
        userId: Id,
        row: OutboxEntity,
    ): suspend () -> Response<String> {
        prepareError?.let { throw it }
        return {
            calls += type
            val error =
                """
                {"error":{"code":"${errorCode ?: "UNAVAILABLE"}",
                "message":"test","traceId":"test","details":{}}}
                """.trimIndent()
            status?.let { Response.error(it, error.toResponseBody()) } ?: Response.success(row.payload)
        }
    }

    override suspend fun ack(
        db: LearnRunDatabase,
        userId: Id,
        row: OutboxEntity,
        body: String,
    ) {
        acked += body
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
