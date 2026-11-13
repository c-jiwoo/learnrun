package com.learnrun.core.data.records

import androidx.room.withTransaction
import app.cash.turbine.Turbine
import app.cash.turbine.test
import com.learnrun.core.data.db.entity.run.RunCompletionOriginEntity
import com.learnrun.core.data.db.entity.run.RunSyncColumns
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.report.UploadHoldRepositoryImpl
import com.learnrun.core.data.repository.RunCompletionNotifier
import com.learnrun.core.data.repository.RunRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.data.sync.SyncScheduler
import com.learnrun.core.data.sync.saveServerRun
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.port.CompletionOrigin
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.core.domain.port.SyncReason
import com.learnrun.core.domain.port.SyncStatus
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.domain.report.DiscardOutcome
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.records.RecordsScenario
import com.learnrun.core.fixtures.records.RecordsScenarios
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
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
import java.time.Duration
import java.time.Instant
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DistanceMilestoneRepositoryTest {
    private lateinit var account: TestAccount
    private val clock = RecordsScenarios.clock()
    private val ids = SeededIdGenerator(51057)
    private lateinit var repository: DistanceMilestoneRepositoryImpl
    private lateinit var completion: MilestoneOnRunCompleted
    private val scheduled = mutableListOf<Id>()
    private val scheduleEvents = Turbine<Id>()
    private val scheduler =
        object : SyncScheduler {
            override fun enqueue(
                userId: Id,
                delay: Duration,
            ) {
                scheduled += userId
                scheduleEvents.add(userId)
            }

            override fun cancel(userId: Id) = Unit
        }
    private val sync =
        object : SyncCoordinator {
            override fun requestSync(reason: SyncReason) = Unit

            override fun observeStatus() = emptyFlow<SyncStatus>()
        }

    @Before fun setUp() {
        account = TestAccount.open(RecordsScenarios.OWNER)
        repository = DistanceMilestoneRepositoryImpl(account.databases, clock, ids, Random(51), scheduler)
        completion = MilestoneOnRunCompleted(account.databases, clock, ids, scheduler)
    }

    @After fun tearDown() = account.close()

    private fun shortTracking(startedAt: Instant): Tracking =
        Tracking.empty().copy(
            endedAt = startedAt.plusSeconds(120),
            distanceMeters = 300.0,
            elapsedMs = 120_000,
            movingMs = 115_000,
            averagePaceSecPerKm = 383.333,
            trackingEndReason = TrackingEndReason.USER,
            completed = false,
            trackingRuleVersion = "006-1",
        )

    @Test fun `MILESTONE_HOLD short finish waits for keep and discarded run leaves no milestone work`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.MILESTONE_ONCE)
            val base = fixture.foundation.runs.first()
            val run = fixture.foundation.runs.last()
            account.db.runDao().upsertAggregate(base.copy(tracking = base.tracking.copy(distanceMeters = 10_800.0)).toAggregate())
            account.db.runDao().upsertAggregate(run.copy(tracking = run.tracking.copy(endedAt = null)).toAggregate())
            val writer = OutboxWriter(ids)
            val runs =
                RunRepositoryImpl(account.databases, writer, clock, ids, RunCompletionNotifier(), account.consents(writer, clock, ids))
            RunCompletedSubscriber(runs, account.databases, clock, backgroundScope, completion).install()
            val holds = UploadHoldRepositoryImpl(account.databases, clock, sync)
            val short = shortTracking(run.startedAt)
            assertEquals(DomainResult.Success(Unit), runs.finish(run.id, TrackingResult(short), holdUpload = true))
            runCurrent()
            completion.apply(account.databases.current.value!!, run.id.toString(), CompletionOrigin.LOCAL_FINISH)
            assertEquals(
                10_800.0,
                account.db
                    .distanceMilestoneDao()
                    .observeTotal(account.userId.toString())
                    .first(),
                0.0,
            )
            assertTrue(
                account.db
                    .distanceMilestoneDao()
                    .keys(account.userId.toString())
                    .isEmpty(),
            )
            assertTrue(scheduled.isEmpty())
            assertEquals(DomainResult.Success(Unit), holds.release(run.id))
            assertEquals(account.userId, scheduleEvents.awaitItem())
            val row = account.db.distanceMilestoneDao().get(account.userId.toString(), "MARIANA_TRENCH")!!
            assertEquals(run.id.toString(), row.runId)
            assertEquals(11_100.0, row.cumulativeAfterMeters, 0.0)
            assertEquals(listOf(account.userId), scheduled)
            completion.apply(account.databases.current.value!!, run.id.toString(), CompletionOrigin.LOCAL_FINISH)
            assertEquals(listOf(account.userId), scheduled)

            val discardedId = ids.newId()
            val discarded =
                run.copy(
                    id = discardedId,
                    start = run.start.copy(runId = discardedId),
                    tracking = run.tracking.copy(endedAt = null),
                    report = null,
                )
            account.db.runDao().upsertAggregate(discarded.toAggregate())
            assertEquals(DomainResult.Success(Unit), runs.finish(discarded.id, TrackingResult(short), holdUpload = true))
            runCurrent()
            val before = account.outbox().filter { it.kind == com.learnrun.core.data.db.entity.OutboxKind.MILESTONE }
            assertEquals(DomainResult.Success(DiscardOutcome.DISCARDED), holds.discard(discarded.id))
            runCurrent()
            assertNull(account.db.runDao().getRun(discarded.id.toString()))
            assertEquals(before, account.outbox().filter { it.kind == com.learnrun.core.data.db.entity.OutboxKind.MILESTONE })
            assertEquals(listOf(account.userId), scheduled)
        }

    @Test fun `MILESTONE_HOLD discard of a short potential crossing never leaves an orphan mutation`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.MILESTONE_ONCE)
            val base = fixture.foundation.runs.first()
            val run = fixture.foundation.runs.last()
            account.db.runDao().upsertAggregate(base.copy(tracking = base.tracking.copy(distanceMeters = 10_800.0)).toAggregate())
            account.db.runDao().upsertAggregate(run.copy(tracking = run.tracking.copy(endedAt = null)).toAggregate())
            val writer = OutboxWriter(ids)
            val runs =
                RunRepositoryImpl(account.databases, writer, clock, ids, RunCompletionNotifier(), account.consents(writer, clock, ids))
            RunCompletedSubscriber(runs, account.databases, clock, backgroundScope, completion).install()
            val short = shortTracking(run.startedAt)
            assertEquals(DomainResult.Success(Unit), runs.finish(run.id, TrackingResult(short), holdUpload = true))
            runCurrent()
            assertEquals(
                DomainResult.Success(DiscardOutcome.DISCARDED),
                UploadHoldRepositoryImpl(account.databases, clock, sync).discard(run.id),
            )
            runCurrent()
            assertNull(account.db.runDao().getRun(run.id.toString()))
            assertTrue(
                account.db
                    .distanceMilestoneDao()
                    .keys(account.userId.toString())
                    .isEmpty(),
            )
            assertTrue(account.outbox().isEmpty())
            assertTrue(scheduled.isEmpty())
        }

    @Test fun `MILESTONE_HOLD other provisional distance cannot cross a target for finalized run`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.MILESTONE_ONCE)
            val base = fixture.foundation.runs.first()
            val run = fixture.foundation.runs.last()
            val heldId = ids.newId()
            val held =
                run.copy(
                    id = heldId,
                    start = run.start.copy(runId = heldId),
                    tracking = shortTracking(run.startedAt),
                    report = null,
                )
            account.db.runDao().upsertAggregate(base.copy(tracking = base.tracking.copy(distanceMeters = 10_400.0)).toAggregate())
            account.db.runDao().upsertAggregate(held.toAggregate())
            val holds = UploadHoldRepositoryImpl(account.databases, clock, sync)
            assertEquals(DomainResult.Success(Unit), holds.hold(held.id))
            account.db.runDao().upsertAggregate(run.copy(tracking = run.tracking.copy(distanceMeters = 400.0)).toAggregate())
            account.db.runCompletionOriginDao().insertIfAbsent(RunCompletionOriginEntity(run.id.toString(), CompletionOrigin.LOCAL_FINISH))
            completion.apply(account.databases.current.value!!, run.id.toString(), CompletionOrigin.LOCAL_FINISH)
            assertEquals(
                10_800.0,
                account.db
                    .distanceMilestoneDao()
                    .observeTotal(account.userId.toString())
                    .first(),
                0.0,
            )
            assertTrue(
                account.db
                    .distanceMilestoneDao()
                    .keys(account.userId.toString())
                    .isEmpty(),
            )
            assertTrue(account.outbox().isEmpty())
            assertTrue(scheduled.isEmpty())
        }

    @Test fun `MILESTONE_SCHEDULE creation rollback does not wake sync and recovery schedules committed work once`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.MILESTONE_ONCE)
            account.db.seedRecords(fixture)
            val run = fixture.foundation.runs.last()
            account.db.runCompletionOriginDao().insertIfAbsent(RunCompletionOriginEntity(run.id.toString(), CompletionOrigin.LOCAL_FINISH))
            account.failOn("outbox")
            var failed = false
            try {
                completion.apply(account.databases.current.value!!, run.id.toString(), CompletionOrigin.LOCAL_FINISH)
            } catch (_: android.database.sqlite.SQLiteException) {
                failed = true
            }
            assertTrue(failed)
            assertTrue(scheduled.isEmpty())
            assertTrue(account.outbox().isEmpty())
            assertTrue(
                account.db
                    .distanceMilestoneDao()
                    .keys(account.userId.toString())
                    .isEmpty(),
            )
            assertEquals(listOf(run.id.toString()), account.db.distanceMilestoneDao().unprocessed(account.userId.toString()))
            account.clearFailures("outbox")
            val writer = OutboxWriter(ids)
            val runs =
                RunRepositoryImpl(account.databases, writer, clock, ids, RunCompletionNotifier(), account.consents(writer, clock, ids))
            RunCompletedSubscriber(runs, account.databases, clock, backgroundScope, completion).install()
            assertEquals(account.userId, scheduleEvents.awaitItem())
            assertEquals(listOf(account.userId), scheduled)
            assertEquals(listOf("MARIANA_TRENCH"), account.db.distanceMilestoneDao().keys(account.userId.toString()))
            completion.apply(account.databases.current.value!!, run.id.toString(), CompletionOrigin.LOCAL_FINISH)
            assertEquals(listOf(account.userId), scheduled)
        }

    @Test fun `SUM_ALL assessments and repeated persisted ID count once while reads never write`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.SUM_ALL)
            account.db.seedRecords(fixture)
            val run = fixture.foundation.runs.first()
            account.db.runDao().upsertAggregate(run.toAggregate())
            val foreign = fixture.otherUser.runs.first()
            account.db.runDao().upsertAggregate(foreign.toAggregate())
            repository.observeCumulative().test {
                val first = awaitItem()
                val card = if (first.totalMeters == 0.0) awaitItem() else first
                assertEquals(15_000.0, card.totalMeters, 0.0)
                assertTrue(
                    repository.phrasesFor(15_000.0, card.phrases.first().targetKey).first().targetKey != card.phrases.first().targetKey,
                )
                account.db.runDao().upsertAggregate(run.copy(syncState = SyncState.SYNCED).toAggregate())
                runCurrent()
                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
            assertTrue(
                account.db
                    .distanceMilestoneDao()
                    .keys(account.userId.toString())
                    .isEmpty(),
            )
            assertTrue(account.outbox().isEmpty())
        }

    // S15P31E104-579: 기록 탭 누적 거리 카드는 무효 측정 거리를 더하지 않는다.
    @Test fun `INVALID_MEASUREMENT stays out of the cumulative distance card`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.SUM_ALL)
            account.db.seedRecords(fixture)
            val dao = account.db.distanceMilestoneDao()
            val before = dao.observeTotal(account.userId.toString()).first()
            val target = fixture.foundation.runs.first { it.userId == account.userId && it.kind == RunKind.ASSESSMENT }
            account.db.markInvalidMeasurement(target.id.toString(), account.userId.toString())

            val after = dao.observeTotal(account.userId.toString()).first()
            assertTrue(target.tracking.distanceMeters > 0)
            assertEquals(before - target.tracking.distanceMeters, after, 0.001)
            // 이정표 합계도 같은 기준이다.
            assertEquals(after, dao.processedTotal(account.userId.toString()), 0.001)
        }

    // S15P31E104-579: 무효 측정은 이정표 처리만 끝내고 누적에 더하지 않아 이정표가 열리지 않는다.
    @Test fun `INVALID_MEASUREMENT is processed without opening a milestone`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.MILESTONE_ONCE)
            account.db.seedRecords(fixture)
            val run = fixture.foundation.runs.last()
            val id = run.id.toString()
            val user = account.userId.toString()
            account.db.markInvalidMeasurement(id, user)
            account.db.runCompletionOriginDao().insertIfAbsent(RunCompletionOriginEntity(id, CompletionOrigin.LOCAL_FINISH))

            completion.apply(account.databases.current.value!!, id, CompletionOrigin.LOCAL_FINISH)

            val dao = account.db.distanceMilestoneDao()
            assertTrue(dao.keys(user).isEmpty())
            assertTrue(id !in dao.unprocessed(user))
            assertTrue(scheduled.isEmpty())
        }

    // S15P31E104-579: 판정 행이 아직 없는 측정 run도 기다리지 않고 순서대로 처리한다. 무효인지는 결과 화면과 같은 계산으로 가린다.
    @Test fun `UNJUDGED_ASSESSMENT is judged on the spot instead of waiting for its measurement row`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.MILESTONE_ONCE)
            account.db.seedRecords(fixture)
            val run = fixture.foundation.runs.last()
            val id = run.id.toString()
            val user = account.userId.toString()
            // 이동 2분이라 10분 기준에 못 미치는 무효 측정이다. 거리는 이정표를 넘길 만큼 그대로 둔다.
            val invalid =
                run.copy(
                    kind = RunKind.ASSESSMENT,
                    tracking = shortTracking(run.startedAt).copy(distanceMeters = run.tracking.distanceMeters),
                )
            account.db.runDao().upsertAggregate(invalid.toAggregate())
            account.db.runCompletionOriginDao().insertIfAbsent(RunCompletionOriginEntity(id, CompletionOrigin.LOCAL_FINISH))
            val dao = account.db.distanceMilestoneDao()
            assertNull(account.db.stageDao().getMeasurementByRun(id))
            assertTrue(id in dao.unprocessed(user))

            completion.apply(account.databases.current.value!!, id, CompletionOrigin.LOCAL_FINISH)

            assertTrue(dao.keys(user).isEmpty())
            assertTrue(id !in dao.unprocessed(user))
        }

    @Test fun `MILESTONE_ORIGIN live finish and watch events create once without changing source data`() =
        runTest {
            for (origin in listOf(CompletionOrigin.LOCAL_FINISH, CompletionOrigin.WATCH_TRANSFER)) {
                val fixture = RecordsScenarios.generate(RecordsScenario.MILESTONE_ORIGIN)
                account.db.seedRecords(fixture)
                val run = fixture.foundation.runs.last()
                account.db.runDao().upsertAggregate(run.copy(tracking = run.tracking.copy(endedAt = null)).toAggregate())
                val outbox = OutboxWriter(ids)
                val runs =
                    RunRepositoryImpl(account.databases, outbox, clock, ids, RunCompletionNotifier(), account.consents(outbox, clock, ids))
                val subscriberJob = Job(backgroundScope.coroutineContext[Job])
                val subscriberScope = CoroutineScope(backgroundScope.coroutineContext + subscriberJob)
                RunCompletedSubscriber(runs, account.databases, clock, subscriberScope, completion).install()
                assertEquals(DomainResult.Success(Unit), runs.finish(run.id, TrackingResult(run.tracking), origin))
                val row =
                    account.db
                        .distanceMilestoneDao()
                        .observeForRun(account.userId.toString(), run.id.toString())
                        .first { rows -> rows.any { it.targetKey == "MARIANA_TRENCH" } }
                        .single { it.targetKey == "MARIANA_TRENCH" }
                assertEquals(10_000.0, row.cumulativeBeforeMeters, 0.0)
                assertEquals(13_000.0, row.cumulativeAfterMeters, 0.0)
                val original = account.db.runDao().getRun(run.id.toString())!!
                assertEquals(run.start.currentStageNumber, original.start.currentStageNumber)
                assertEquals(run.judgement.promotionApplied, original.judgement.promotionApplied)
                assertEquals(run.tracking.distanceMeters, original.tracking.distanceMeters, 0.0)
                val queued = account.outbox()
                // 같은 이벤트는 다른 run으로 총거리가 늘어난 뒤에도 새 대상을 만들지 않는다.
                val other =
                    fixture.otherUser.runs
                        .first()
                        .let { it.copy(userId = account.userId, tracking = it.tracking.copy(distanceMeters = 98_000.0)) }
                account.db.runDao().upsertAggregate(other.toAggregate())
                completion.apply(account.databases.current.value!!, run.id.toString(), origin)
                assertEquals(listOf("MARIANA_TRENCH"), account.db.distanceMilestoneDao().keys(account.userId.toString()))
                assertEquals(queued, account.outbox())
                assertEquals(original, account.db.runDao().getRun(run.id.toString()))
                // 각 origin은 독립 계정 DB에서 검증한다.
                subscriberJob.cancelAndJoin()
                account.close()
                account = TestAccount.open(RecordsScenarios.OWNER)
                completion = MilestoneOnRunCompleted(account.databases, clock, ids)
            }
        }

    @Test fun `MILESTONE_ONCE buffered completions retain the crossing and recover after restart`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.MILESTONE_ONCE)
            account.db.seedRecords(fixture)
            val first = fixture.foundation.runs.last()
            val second = first.copy(id = ids.newId(), startedAt = first.startedAt.plusSeconds(60))
            account.db.runDao().upsertAggregate(second.toAggregate())
            for (run in listOf(first, second)) {
                account.db.runCompletionOriginDao().insertIfAbsent(
                    RunCompletionOriginEntity(run.id.toString(), CompletionOrigin.LOCAL_FINISH),
                )
            }
            // 두 완료가 저장된 뒤 시작 시 복구와 뒤쪽 hot 이벤트가 겹친다.
            val outbox = OutboxWriter(ids)
            val runs =
                RunRepositoryImpl(account.databases, outbox, clock, ids, RunCompletionNotifier(), account.consents(outbox, clock, ids))
            RunCompletedSubscriber(runs, account.databases, clock, backgroundScope, completion).install()
            completion.apply(account.databases.current.value!!, second.id.toString(), CompletionOrigin.LOCAL_FINISH)
            runCurrent()
            val crossing = account.db.distanceMilestoneDao().get(account.userId.toString(), "MARIANA_TRENCH")!!
            assertEquals(first.id.toString(), crossing.runId)
            assertEquals(10_000.0, crossing.cumulativeBeforeMeters, 0.0)
            assertEquals(13_000.0, crossing.cumulativeAfterMeters, 0.0)
            val queued = account.outbox()
            completion.apply(account.databases.current.value!!, first.id.toString(), CompletionOrigin.LOCAL_FINISH)
            assertEquals(queued, account.outbox())
            assertEquals(first.toAggregate().run, account.db.runDao().getRun(first.id.toString()))
        }

    @Test fun `MILESTONE_RESTORE cursor runs and legacy or foreign origins never create`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.MILESTONE_RESTORE)
            account.db.seedRecords(fixture)
            val run = fixture.foundation.runs.last()
            account.db.withTransaction { account.db.saveServerRun(run, RunSyncColumns.NEW, null) }
            val opened = account.databases.current.value!!
            completion.apply(opened, run.id.toString(), CompletionOrigin.SYNC_RESTORE)
            completion.apply(opened, run.id.toString(), CompletionOrigin.LOCAL_FINISH)
            val foreign = fixture.otherUser.runs.first()
            account.db.runDao().upsertAggregate(foreign.toAggregate())
            account.db.runCompletionOriginDao().insertIfAbsent(
                RunCompletionOriginEntity(foreign.id.toString(), CompletionOrigin.LOCAL_FINISH),
            )
            completion.apply(opened, foreign.id.toString(), CompletionOrigin.LOCAL_FINISH)
            assertTrue(
                account.db
                    .distanceMilestoneDao()
                    .keys(account.userId.toString())
                    .isEmpty(),
            )
            assertTrue(account.outbox().isEmpty())
            assertTrue(repository.markCelebrated(foreign.id, "MARIANA_TRENCH") is DomainResult.Failure)
            account.databases.lock()
            completion.apply(opened, run.id.toString(), CompletionOrigin.LOCAL_FINISH)
            assertTrue(repository.markCelebrated(run.id, "MARIANA_TRENCH") is DomainResult.Failure)
            assertTrue(repository.observeForRun(run.id).first().isEmpty())
            assertEquals(0.0, repository.observeCumulative().first().totalMeters, 0.0)
        }

    @Test fun `MILESTONE_ONCE celebration and outbox roll back together and keep first timestamp`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.MILESTONE_ONCE)
            account.db.seedRecords(fixture)
            val run = fixture.foundation.runs.last()
            account.db.runCompletionOriginDao().insertIfAbsent(RunCompletionOriginEntity(run.id.toString(), CompletionOrigin.LOCAL_FINISH))
            completion.apply(account.databases.current.value!!, run.id.toString(), CompletionOrigin.LOCAL_FINISH)
            val row = account.db.distanceMilestoneDao().get(account.userId.toString(), "MARIANA_TRENCH")!!
            val before = account.outbox()
            scheduled.clear()
            account.failOn("outbox")
            assertTrue(repository.markCelebrated(run.id, row.targetKey) is DomainResult.Failure)
            assertNull(
                account.db
                    .distanceMilestoneDao()
                    .get(row.userId, row.targetKey)!!
                    .celebratedAt,
            )
            assertEquals(before, account.outbox())
            assertTrue(scheduled.isEmpty())
            account.clearFailures("outbox")
            val firstAt = clock.now()
            assertEquals(DomainResult.Success(Unit), repository.markCelebrated(run.id, row.targetKey))
            clock.advance(java.time.Duration.ofMinutes(5))
            assertEquals(DomainResult.Success(Unit), repository.markCelebrated(run.id, row.targetKey))
            assertEquals(before.size + 1, account.outbox().size)
            assertEquals(listOf(account.userId), scheduled)
            assertEquals(
                firstAt,
                account.db
                    .distanceMilestoneDao()
                    .get(row.userId, row.targetKey)!!
                    .celebratedAt,
            )
            assertTrue(
                repository.markCelebrated(
                    fixture.foundation.runs
                        .first()
                        .id,
                    row.targetKey,
                ) is DomainResult.Failure,
            )
            assertEquals(listOf(row.targetKey), repository.observeForRun(run.id).first { it.isNotEmpty() }.map { it.targetKey })
        }
}
