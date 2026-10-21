package com.learnrun.core.data.stage

import androidx.room.withTransaction
import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.data.sync.OutboxWriter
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
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
            if (guide) account.db.weeklyRunGuideDao().merge(sample.weeklyRunGuides.single().toEntity())
            if (state) account.db.stageDao().upsertStage(sample.stageState!!.toEntity())
        }
    }

    /** 이 id 앞의 미확정 기록을 실제 관찰자가 한번 훑었다는 표식이다. */
    private suspend fun marker(owner: Id = account.userId) {
        val run = assessment(999).copy(userId = owner)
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
