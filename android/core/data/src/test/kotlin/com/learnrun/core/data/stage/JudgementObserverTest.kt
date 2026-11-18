package com.learnrun.core.data.stage

import android.database.sqlite.SQLiteException
import androidx.room.withTransaction
import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.Report
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.port.StageDecision
import com.learnrun.core.domain.port.StageRepository
import com.learnrun.core.domain.report.StageFinalizeResult
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.fixtures.SampleBundle
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** T042: 외부 콜백 없이 실제 Room invalidation이 T043 원자적 저장까지 이어지는지 검사한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class JudgementObserverTest {
    private lateinit var account: TestAccount
    private lateinit var sample: SampleBundle
    private lateinit var repository: StageRepositoryImpl
    private val clock = FixedClock(RunFixtures.START.plusSeconds(7_200), RunFixtures.SEOUL)
    private val engine = StageRuleEngineImpl()
    private val failures = CopyOnWriteArrayList<Throwable>()
    private val markerGeneration = AtomicInteger()
    private val scope =
        CoroutineScope(
            SupervisorJob() + Dispatchers.Default +
                CoroutineExceptionHandler {
                    _,
                    cause,
                    ->
                    failures.add(cause)
                },
        )

    @Before
    fun setUp() {
        account = TestAccount.open()
        val ids = SeededIdGenerator(42)
        repository = StageRepositoryImpl(account.databases, OutboxWriter(ids), clock, engine, ids)
        sample = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 42, clock, account.userId)
    }

    @After
    fun tearDown() =
        runBlocking {
            scope.coroutineContext[kotlinx.coroutines.Job]!!.cancelAndJoin()
            account.close()
            assertTrue("관찰 실패가 앱 scope로 새면 안 된다: $failures", failures.isEmpty())
        }

    @Test
    fun `시작 전 저장된 종료 기록을 설치 때 처리하고 중복 설치는 같은 관찰자를 쓴다`() =
        runBlocking {
            seed()
            val run = stageRun(100)
            store(run)
            val applier = applier()
            val installed = applier.install()
            assertSame(installed, applier.install())
            val saved = awaitFinal(run.id)
            assertEquals(JudgementStatus.PASSED, saved.judgement.status)
            assertTrue(saved.judgement.promotionApplied)
            assertEquals(run.start, saved.start)
            assertEquals(run.tracking, saved.tracking)
            assertEquals(run.report, saved.report)
            assertProgress(run.id)
            delay(150)
            assertEquals(1, judgementWrites(run.id))
        }

    @Test
    fun `sync처럼 report를 Room에 직접 가져오면 한번 판정하고 진행 중 기록은 건드리지 않는다`() =
        runBlocking {
            seed()
            val pending = stageRun(100).copy(report = null)
            val ongoing = stageRun(101).copy(tracking = Tracking.empty(), report = null)
            store(pending)
            store(ongoing)
            val calls = AtomicInteger()
            val applier = applier(countingRepository(calls))
            applier.install()
            marker()
            assertEquals(0, calls.get())
            val before = account.db.runDao().getAggregate(ongoing.id.toString())
            // SyncCoordinator 의존이나 009 콜백 없이 동일한 DB 트랜잭션을 흉내 낸다.
            account.db.withTransaction { store(pending.copy(report = report())) }
            awaitFinal(pending.id)
            assertProgress(pending.id)
            assertEquals(before, account.db.runDao().getAggregate(ongoing.id.toString()))
            delay(150)
            assertEquals(1, calls.get())
            assertEquals(1, judgementWrites(pending.id))
        }

    @Test
    fun `report 없는 65개 도전은 쓰기나 반복 호출 없이 뒤 페이지 유지 기록 처리를 허용한다`() =
        runBlocking {
            seed()
            for (i in 100..164) store(stageRun(i).copy(report = null))
            val maintenance = stageRun(200, RunKind.MAINTENANCE).copy(report = null)
            store(maintenance)
            val calls = AtomicInteger()
            val applier = applier(countingRepository(calls))
            val page = applier.scanOnce(limit = 2)
            assertEquals(RunFixtures.runId(101).toString(), page.nextAfterId)
            assertFalse(page.retryRequired)
            assertEquals(0, calls.get())
            applier.install()
            assertEquals(JudgementStatus.NOT_APPLICABLE, awaitFinal(maintenance.id).judgement.status)
            delay(250)
            assertEquals(1, calls.get())
            assertEquals(
                65,
                account.db
                    .runDao()
                    .pendingJudgementIds(account.userId.toString(), null, 100)
                    .size,
            )
            assertEquals(0, judgementWrites(RunFixtures.runId(100)))
            assertFalse(applier.scanOnce().retryRequired)
        }

    @Test
    fun `스테이지 없이 종료한 첫 측정도 앱 시작 스캔에서 확정한다`() =
        runBlocking {
            val run = assessment(100)
            store(run)
            applier().install()
            val saved = awaitFinal(run.id)
            assertEquals(JudgementStatus.NOT_APPLICABLE, saved.judgement.status)
            assertEquals(false, saved.judgement.stageRunRecognized)
            assertNull(account.db.stageDao().getStage(account.userId.toString()))
            assertEquals(1, judgementWrites(run.id))
        }

    @Test
    fun `사다리만 늦게 복원돼도 기존 PENDING을 다시 처리한다`() =
        runBlocking {
            seed(ladder = false)
            val run = stageRun(100)
            store(run)
            applier().install()
            marker()
            assertEquals(JudgementStatus.PENDING, stored(run.id).judgement.status)
            account.db.stageLadderDao().insert(sample.stageLadders.single().toEntity())
            awaitFinal(run.id)
            assertProgress(run.id)
        }

    @Test
    fun `stage만 늦게 복원돼도 기존 PENDING을 다시 처리한다`() =
        runBlocking {
            seed(state = false)
            val run = stageRun(100)
            store(run)
            applier().install()
            marker()
            account.db.stageDao().upsertStage(sample.stageState!!.toEntity())
            awaitFinal(run.id)
            assertProgress(run.id)
        }

    @Test
    fun `이전 소속 주 guide만 늦게 복원돼도 재시도하고 현재 주로 옮기지 않는다`() =
        runBlocking {
            seed(guide = false)
            val originalWeek = sample.weeklyRunGuides.single().weekStart
            val run = stageRun(100)
            store(run)
            clock.advance(java.time.Duration.ofDays(7))
            applier().install()
            marker()
            assertEquals(JudgementStatus.PENDING, stored(run.id).judgement.status)
            account.db.weeklyRunGuideDao().merge(sample.weeklyRunGuides.single().toEntity())
            awaitFinal(run.id)
            val old =
                account.db
                    .weeklyRunGuideDao()
                    .get(account.userId.toString(), originalWeek)!!
                    .toDomain()
            assertEquals(setOf(run.id), old.recognizedRunIds)
            assertEquals(
                0,
                account.db
                    .stageDao()
                    .getStage(account.userId.toString())!!
                    .weeklyCompletedRuns,
            )
        }

    @Test
    fun `Room 저장 일시 실패는 지연 후 재시도하며 다른 기록을 막거나 앱 scope를 취소하지 않는다`() =
        runBlocking {
            seed()
            val run = stageRun(100)
            store(run)
            account.failOn("outbox", condition = "NEW.entity_id = '${run.id}'")
            val sentinel = assessment(999)
            store(sentinel)
            val attempted = CompletableDeferred<Unit>()
            val calls = AtomicInteger()
            val wrapped =
                object : StageRepository by repository {
                    override suspend fun finalizeJudgement(
                        runId: Id,
                        result: StageDecision,
                    ): DomainResult<Unit> {
                        if (runId == run.id) calls.incrementAndGet()
                        val saved = repository.finalizeJudgement(runId, result)
                        if (runId == run.id && saved is DomainResult.Failure) attempted.complete(Unit)
                        return saved
                    }
                }
            applier(wrapped).install()
            withTimeout(10_000) { attempted.await() }
            awaitFinal(sentinel.id)
            delay(150)
            assertEquals(1, calls.get())
            assertEquals(0, judgementWrites(run.id))
            account.clearFailures("outbox")
            awaitFinal(run.id)
            assertTrue(calls.get() >= 2)
            assertEquals(1, judgementWrites(run.id))
            assertProgress(run.id)
        }

    @Test
    fun `예외가 난 저장 호출도 지연 재시도하고 다음 기록은 처리한다`() =
        runBlocking {
            seed()
            val run = stageRun(100)
            store(run)
            val calls = AtomicInteger()
            val wrapped =
                object : StageRepository by repository {
                    override suspend fun finalizeJudgement(
                        runId: Id,
                        result: StageDecision,
                    ): DomainResult<Unit> {
                        if (runId == run.id && calls.incrementAndGet() == 1) throw IllegalStateException("temporary repository failure")
                        return repository.finalizeJudgement(runId, result)
                    }
                }
            applier(wrapped).install()
            marker()
            awaitFinal(run.id)
            assertTrue(calls.get() >= 2)
            assertEquals(1, judgementWrites(run.id))
        }

    @Test
    fun `검증 충돌과 의존 데이터 부족은 시간 재시도 없이 뒤 페이지를 처리한다`() =
        runBlocking {
            seed()
            val blocked = (100..164).map { stageRun(it) }
            blocked.forEach { store(it) }
            val calls = AtomicInteger()
            val delays = Channel<Long>(Channel.UNLIMITED)
            val wrapped =
                object : StageRepository by repository {
                    override suspend fun finalizeJudgement(
                        runId: Id,
                        result: StageDecision,
                    ): DomainResult<Unit> {
                        if (runId != RunFixtures.runId(999)) {
                            val error =
                                if (calls.incrementAndGet() % 2 ==
                                    0
                                ) {
                                    DomainError.Conflict("MISMATCH")
                                } else {
                                    DomainError.Validation("MISMATCH")
                                }
                            return DomainResult.Failure(error)
                        }
                        return repository.finalizeJudgement(runId, result)
                    }
                }
            JudgementApplier(account.databases, engine, wrapped, clock, scope) { delays.send(it) }.install()
            marker()
            assertEquals(65, calls.get())
            assertTrue(delays.tryReceive().isFailure)
            // 같은 값의 Room 쓰기도 재검증/타이머 루프를 만들지 않는다.
            store(blocked.first())
            marker()
            assertEquals(65, calls.get())
            assertTrue(delays.tryReceive().isFailure)
            assertEquals(0, judgementWrites(blocked.first().id))
        }

    @Test
    fun `판정하지 못한 기록은 입력 지문이 같으면 다시 보지 않고 입력이 바뀌면 다시 판정한다`() =
        runBlocking {
            seed()
            val run = stageRun(100)
            store(run)
            val calls = AtomicInteger()
            val wrapped =
                object : StageRepository by repository {
                    override suspend fun finalizeJudgement(
                        runId: Id,
                        result: StageDecision,
                    ): DomainResult<Unit> {
                        if (runId == RunFixtures.runId(999)) return repository.finalizeJudgement(runId, result)
                        calls.incrementAndGet()
                        return DomainResult.Failure(DomainError.Conflict("MISMATCH"))
                    }
                }
            applier(wrapped).install()
            marker()
            assertEquals(1, calls.get())
            // 입력 전체 대신 지문을 들고 있어도 같은 값의 쓰기는 새 작업이 아니다.
            store(run)
            marker()
            assertEquals(1, calls.get())
            store(run.copy(tracking = run.tracking.copy(distanceMeters = run.tracking.distanceMeters + 1.0)))
            marker()
            assertEquals(2, calls.get())
        }

    @Test
    fun `없는 사다리와 잘못 복원된 상태는 타이머 없이 실제 수정 알림을 기다린다`() =
        runBlocking {
            seed(ladder = false)
            val run = stageRun(100)
            store(run)
            val calls = AtomicInteger()
            val delays = Channel<Long>(Channel.UNLIMITED)
            val installed =
                JudgementApplier(
                    account.databases,
                    engine,
                    countingRepository(calls),
                    clock,
                    scope,
                ) { delays.send(it) }.install()
            marker()
            assertEquals(0, calls.get())
            assertTrue(delays.tryReceive().isFailure)
            val valid = sample.stageState!!
            account.db.stageDao().upsertStage(
                valid.copy(targetPace = valid.targetPace.copy(slowSecPerKm = valid.targetPace.slowSecPerKm + 1)).toEntity(),
            )
            account.db.stageLadderDao().insert(sample.stageLadders.single().toEntity())
            marker()
            assertEquals(0, calls.get())
            assertTrue(delays.tryReceive().isFailure)
            account.db.stageDao().upsertStage(valid.toEntity())
            awaitFinal(run.id)
            assertTrue(installed.isActive)
            assertEquals(1, judgementWrites(run.id))
        }

    @Test
    fun `일시 실패는 2 4 8초까지만 ID 재시도하고 내부 알림 뒤에도 실제 변경으로 복구한다`() =
        runBlocking {
            seed()
            val run = stageRun(100)
            store(run)
            val calls = AtomicInteger()
            val attempts = Channel<Unit>(Channel.UNLIMITED)
            val delays = Channel<Long>(Channel.UNLIMITED)
            val permits = Channel<Unit>(Channel.UNLIMITED)
            val recover = AtomicBoolean(false)
            val wrapped =
                object : StageRepository by repository {
                    override suspend fun finalizeJudgement(
                        runId: Id,
                        result: StageDecision,
                    ): DomainResult<Unit> {
                        if (runId == run.id) {
                            calls.incrementAndGet()
                            if (!recover.get()) {
                                // 일부 호출자가 같은 행을 다시 쓰고 실패해도 입력 내용은 바뀌지 않는다.
                                store(run)
                                attempts.send(Unit)
                                return DomainResult.Failure(DomainError.Unavailable())
                            }
                        }
                        return repository.finalizeJudgement(runId, result)
                    }
                }
            val installed =
                JudgementApplier(account.databases, engine, wrapped, clock, scope) {
                    delays.send(it)
                    permits.receive()
                }.install()
            for ((index, wait) in listOf(2_000L, 4_000L, 8_000L).withIndex()) {
                withTimeout(10_000) { attempts.receive() }
                assertEquals(wait, withTimeout(10_000) { delays.receive() })
                assertEquals(index + 1, calls.get())
                permits.send(Unit)
            }
            withTimeout(10_000) { attempts.receive() }
            marker() // 한도 뒤에 밀린 내부 invalidation도 모두 처리할 수 있어야 한다.
            assertEquals(4, calls.get())
            assertTrue(delays.tryReceive().isFailure)
            assertTrue(installed.isActive)
            assertEquals(JudgementStatus.PENDING, stored(run.id).judgement.status)
            recover.set(true)
            store(run.copy(report = report().copy(perceivedExertion = 4)))
            awaitFinal(run.id)
            assertEquals(5, calls.get())
            assertEquals(1, judgementWrites(run.id))
        }

    @Test
    fun `재시도 대기 중 계정 전환은 대기를 취소하고 새 계정 스캔을 설치한다`() =
        runBlocking {
            seed()
            val run = stageRun(100)
            store(run)
            val waiting = CompletableDeferred<Unit>()
            val cancelled = CompletableDeferred<Unit>()
            val wrapped =
                object : StageRepository by repository {
                    override suspend fun finalizeJudgement(
                        runId: Id,
                        result: StageDecision,
                    ): DomainResult<Unit> =
                        if (runId == run.id && account.databases.currentUserId() == account.userId) {
                            DomainResult.Failure(DomainError.Offline)
                        } else {
                            repository.finalizeJudgement(runId, result)
                        }
                }
            JudgementApplier(account.databases, engine, wrapped, clock, scope) {
                waiting.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    cancelled.complete(Unit)
                }
            }.install()
            withTimeout(10_000) { waiting.await() }
            val nextUser = RunFixtures.runId(902)
            account.databases.open(nextUser)
            withTimeout(10_000) { cancelled.await() }
            val next = assessment(100).copy(userId = nextUser)
            store(next)
            assertEquals(JudgementStatus.NOT_APPLICABLE, awaitFinal(next.id).judgement.status)
            assertEquals(1, judgementWrites(next.id))
        }

    @Test
    fun `일시 Unavailable은 지연 한 번 뒤 성공하면 재시도를 끝낸다`() =
        runBlocking {
            seed()
            val run = stageRun(100)
            store(run)
            val calls = AtomicInteger()
            val waits = Channel<Long>(Channel.UNLIMITED)
            val proceed = CompletableDeferred<Unit>()
            val wrapped =
                object : StageRepository by repository {
                    override suspend fun finalizeJudgement(
                        runId: Id,
                        result: StageDecision,
                    ): DomainResult<Unit> {
                        if (runId == run.id && calls.incrementAndGet() == 1) return DomainResult.Failure(DomainError.Unavailable())
                        return repository.finalizeJudgement(runId, result)
                    }
                }
            JudgementApplier(account.databases, engine, wrapped, clock, scope) {
                waits.send(it)
                proceed.await()
            }.install()
            assertEquals(2_000L, withTimeout(10_000) { waits.receive() })
            assertEquals(1, calls.get())
            proceed.complete(Unit)
            awaitFinal(run.id)
            marker()
            assertEquals(2, calls.get())
            assertTrue(waits.tryReceive().isFailure)
            assertEquals(1, judgementWrites(run.id))
        }

    @Test
    fun `009 종료 처리 판정은 일시 실패를 한 번 다시 하고 그래도 안 되면 재시도 필요를 알린다`() =
        runBlocking {
            seed()
            val run = stageRun(100)
            store(run)
            val failures = AtomicInteger(1)
            val waits = mutableListOf<Long>()
            val wrapped =
                object : StageRepository by repository {
                    override suspend fun finalizeJudgement(
                        runId: Id,
                        result: StageDecision,
                    ): DomainResult<Unit> {
                        if (runId == run.id && failures.getAndDecrement() > 0) return DomainResult.Failure(DomainError.Unavailable())
                        return repository.finalizeJudgement(runId, result)
                    }
                }
            val failing =
                object : StageRepository by repository {
                    override suspend fun finalizeJudgement(
                        runId: Id,
                        result: StageDecision,
                    ): DomainResult<Unit> = DomainResult.Failure(DomainError.Unavailable())
                }
            // 감시를 설치하지 않고 종료 처리 진입점만 부른다. 두 번 모두 실패하면 재시도가 필요하다고 알린다.
            assertEquals(
                StageFinalizeResult.RETRY_NEEDED,
                JudgementApplier(account.databases, engine, failing, clock, scope) { waits += it }.finalizeRun(run.id),
            )
            assertEquals(listOf(2_000L), waits)
            assertEquals(JudgementStatus.PENDING, stored(run.id).judgement.status)

            // 한 번 실패한 뒤 성공하면 처리했다고 알린다.
            waits.clear()
            val applier = JudgementApplier(account.databases, engine, wrapped, clock, scope) { waits += it }
            assertEquals(StageFinalizeResult.PROCESSED, applier.finalizeRun(run.id))
            assertEquals(listOf(2_000L), waits)
            assertTrue(stored(run.id).judgement.status != JudgementStatus.PENDING)

            account.databases.lock()
            assertEquals(StageFinalizeResult.NO_DATABASE, applier.finalizeRun(run.id))
        }

    @Test
    fun `로그아웃은 진행 중 판정 호출을 취소하고 새 계정의 같은 runId를 이전 결정으로 쓰지 않는다`() =
        runBlocking {
            seed()
            val old = stageRun(100)
            store(old)
            val entered = CompletableDeferred<Unit>()
            val cancelled = CompletableDeferred<Unit>()
            val wrapped =
                object : StageRepository by repository {
                    override suspend fun finalizeJudgement(
                        runId: Id,
                        result: StageDecision,
                    ): DomainResult<Unit> {
                        if (account.databases.currentUserId() == account.userId && runId == old.id) {
                            entered.complete(Unit)
                            try {
                                awaitCancellation()
                            } finally {
                                cancelled.complete(Unit)
                            }
                        }
                        return repository.finalizeJudgement(runId, result)
                    }
                }
            applier(wrapped).install()
            withTimeout(10_000) { entered.await() }
            account.databases.lock()
            withTimeout(10_000) { cancelled.await() }
            val nextUser = RunFixtures.runId(900)
            account.databases.open(nextUser)
            sample = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 42, clock, nextUser)
            seed()
            val next = stageRun(100).copy(userId = nextUser, report = null)
            store(next)
            marker(nextUser)
            assertEquals(JudgementStatus.PENDING, stored(next.id).judgement.status)
            assertEquals(0, judgementWrites(next.id))
            store(next.copy(report = report()))
            assertTrue(awaitFinal(next.id).judgement.promotionApplied)
            assertEquals(nextUser, stored(next.id).userId)
            assertEquals(1, judgementWrites(next.id))
        }

    @Test
    fun `직접 계정 전환도 이전 재시도를 중단하고 새 계정 시작 스캔을 한다`() =
        runBlocking {
            seed()
            store(stageRun(100).copy(report = null))
            applier().install()
            marker()
            val nextUser = RunFixtures.runId(901)
            account.databases.open(nextUser)
            val run = assessment(100).copy(userId = nextUser)
            store(run)
            assertEquals(JudgementStatus.NOT_APPLICABLE, awaitFinal(run.id).judgement.status)
            assertEquals(1, judgementWrites(run.id))
        }

    @Test
    fun `닫힌 뒤 다시 열린 이전 DB의 관찰 오류도 다음 계정 관찰로 넘긴다`() =
        runBlocking {
            seed()
            val previous = account.db
            val failed = CompletableDeferred<Unit>()
            // 관찰자를 한 스레드에서 돌려, 그 스레드의 다음 작업을 기다리면 catch 경계 처리가 끝난 것으로 볼 수 있게 한다.
            val executor = Executors.newSingleThreadExecutor()
            val dispatcher = executor.asCoroutineDispatcher()
            val local = CoroutineScope(SupervisorJob() + dispatcher + CoroutineExceptionHandler { _, cause -> failures.add(cause) })
            try {
                // 이전 DB에서만 저장을 Unavailable로 돌려 재시도 대기로 들어가게 한다.
                val unavailable =
                    object : StageRepository by repository {
                        override suspend fun finalizeJudgement(
                            runId: Id,
                            result: StageDecision,
                        ): DomainResult<Unit> =
                            if (account.databases.currentOrNull() === previous) {
                                DomainResult.Failure(DomainError.Unavailable())
                            } else {
                                repository.finalizeJudgement(runId, result)
                            }
                    }
                val applier =
                    JudgementApplier(account.databases, engine, unavailable, clock, local) { millis ->
                        if (account.databases.currentOrNull() === previous && !failed.isCompleted) {
                            // provider가 이전 DB를 닫고 새 계정을 게시하기 전 구간이다. in-memory Room은 close 뒤
                            // 남은 쿼리가 DB를 다시 열 수 있어 isOpen이 true인 상태를 고정한다.
                            previous.close()
                            previous.openHelper.writableDatabase
                            check(previous.isOpen)
                            failed.complete(Unit)
                            throw SQLiteException("Connection pool is closed")
                        }
                        delay(millis)
                    }
                store(stageRun(100))
                applier.install()
                withTimeout(10_000) { failed.await() }
                // catch 경계는 오류를 던진 스레드에서 바로 돈다. 그 스레드가 비면 경계가 current를 본 뒤다.
                // 그 전에 계정을 바꾸면 이전 코드도 current 변경으로 오류를 버려 회귀를 잡지 못한다.
                withContext(dispatcher) {}
                assertSame(previous, account.databases.currentOrNull())
                val nextUser = RunFixtures.runId(902)
                account.databases.open(nextUser)
                val run = assessment(100).copy(userId = nextUser)
                store(run)
                assertEquals(JudgementStatus.NOT_APPLICABLE, awaitFinal(run.id).judgement.status)
            } finally {
                local.coroutineContext[kotlinx.coroutines.Job]!!.cancelAndJoin()
                executor.shutdown()
            }
        }

    private fun applier(writer: StageRepository = repository) = JudgementApplier(account.databases, engine, writer, clock, scope)

    private fun countingRepository(calls: AtomicInteger): StageRepository =
        object : StageRepository by repository {
            override suspend fun finalizeJudgement(
                runId: Id,
                result: StageDecision,
            ): DomainResult<Unit> {
                if (runId != RunFixtures.runId(999)) calls.incrementAndGet()
                return repository.finalizeJudgement(runId, result)
            }
        }

    private suspend fun seed(
        ladder: Boolean = true,
        state: Boolean = true,
        guide: Boolean = true,
    ) {
        account.db.withTransaction {
            account.db.userProfileDao().upsert(sample.profile.toEntity(null, null))
            account.db.stageDao().upsertMeasurements(sample.measurements.map { it.toEntity() })
            account.db.stageDao().upsertReservations(sample.ladderReservations.map { it.toEntity() })
            if (ladder) account.db.stageLadderDao().insert(sample.stageLadders.single().toEntity())
            // 30분 늘리기 여정 표본(T136)이라 001 Journey도 넣는다.
            account.db.journeyDao().upsertJourneys(sample.journeys.map { it.toEntity() })
            if (guide) account.db.weeklyRunGuideDao().merge(sample.weeklyRunGuides.single().toEntity())
            if (state) account.db.stageDao().upsertStage(sample.stageState!!.toEntity())
        }
    }

    /** 이 id 앞의 미확정 기록을 실제 관찰자가 한번 훑었다는 표식이다. */
    private suspend fun marker(owner: Id = account.userId) {
        val base = assessment(999)
        val run =
            base.copy(
                userId = owner,
                tracking = base.tracking.copy(endedAt = base.endedAt!!.plusMillis(markerGeneration.incrementAndGet().toLong())),
            )
        store(run)
        awaitFinal(run.id)
    }

    private fun assessment(number: Int): RunRecord =
        RunFixtures.freshAssessmentRun(RunFixtures.runId(number), clock.now().minusSeconds(7_200)).let {
            it.copy(tracking = it.tracking.copy(endedAt = clock.now().minusSeconds(1)))
        }

    private fun stageRun(
        number: Int,
        kind: RunKind = RunKind.CHALLENGE,
    ): RunRecord {
        val base = assessment(number)
        val state = sample.stageState!!
        val ladder = sample.stageLadders.single()
        val target = state.currentStageNumber + if (kind == RunKind.CHALLENGE) 1 else 0
        val step = LadderCalculator().stepAt(ladder, target)!!
        return base.copy(
            userId = sample.profile.userId,
            kind = kind,
            goalSnapshot = GoalSnapshot(GoalSnapshotKind.STAGE, step.maintenanceGoal, ladder.id, target, null, null),
            start =
                base.start.copy(
                    axis = ladder.axis,
                    targetDistanceMeters = ladder.targetDistanceMeters,
                    ladderId = ladder.id,
                    journeyId = ladder.journeyId,
                    journeyKind = ladder.kind,
                    stageRuleVersion = ladder.ruleVersion.takeIf { ladder.isJourney },
                    currentStageNumber = state.currentStageNumber,
                    selectedStageNumber = state.currentStageNumber,
                    challengeStageNumber = if (kind == RunKind.CHALLENGE) target else null,
                    challengeGoal = if (kind == RunKind.CHALLENGE) step.maintenanceGoal else null,
                    targetPace = step.paceRange,
                ),
            tracking =
                base.tracking.copy(
                    elapsedMs = 3_600_000,
                    movingMs = 3_600_000,
                    maxContinuousMovingMs = 3_600_000,
                    durationGoalAchieved = true,
                    distanceMeters = 6_000.0,
                    averagePaceSecPerKm = 600.0,
                    completed = true,
                    trackingEndReason = TrackingEndReason.GOAL,
                ),
            report = report(),
        )
    }

    private fun report() =
        Report(
            perceivedExertion = 3,
            inRangeTimeRatio = 0.8,
            splitPaceVariationSecPerKm = null,
            splitPaceCv = null,
            passed = true,
            calories = null,
            targetDistanceMeasurement = null,
            recommendation = null,
            ruleVersion = "009-1",
            improvement = null,
            gapSource = null,
            elevationProfile = null,
        )

    private suspend fun store(run: RunRecord) = account.db.runDao().upsertAggregate(run.toAggregate())

    private suspend fun stored(id: Id) =
        account.db
            .runDao()
            .getAggregate(id.toString())!!
            .toDomain()

    private suspend fun awaitFinal(id: Id): RunRecord =
        withTimeout(10_000) {
            account.db
                .runDao()
                .observeAggregate(id.toString())
                .first {
                    it?.run?.judgement?.status != JudgementStatus.PENDING && it != null
                }!!
                .toDomain()
        }

    private suspend fun judgementWrites(id: Id) = account.outbox().count { it.entityId == id.toString() && it.section == "judgement" }

    private suspend fun assertProgress(id: Id) {
        val state = account.db.stageDao().getStage(sample.profile.userId.toString())!!
        assertEquals(6, state.currentStageNumber)
        assertEquals(1, state.weeklyCompletedRuns)
        val guide =
            account.db
                .weeklyRunGuideDao()
                .get(sample.profile.userId.toString(), state.belongingWeek)!!
                .toDomain()
        assertEquals(setOf(id), guide.recognizedRunIds)
    }
}
