package com.learnrun.core.data.stage

import android.content.Context
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.data.stage.usecase.ObserveTodayRunPlan
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.Report
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.port.StageDecision
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.fixtures.SampleBundle
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/** T054: 실제 판정 스캔과 Room 저장을 거쳐 추가 회차·측정 제외·소속 주를 검증한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExtraRunJudgementPersistenceTest {
    private lateinit var account: TestAccount
    private lateinit var sample: SampleBundle
    private lateinit var repository: StageRepositoryImpl
    private val clock = FixedClock(RunFixtures.START.plusSeconds(7_200), RunFixtures.SEOUL)
    private val engine = StageRuleEngineImpl()
    private val calculator = LadderCalculator()
    private val ids = SeededIdGenerator(54)
    private val week = LocalDate.of(2026, 10, 19)

    @Before
    fun setUp() {
        account = TestAccount.open()
        repository = StageRepositoryImpl(account.databases, OutboxWriter(ids), clock, engine, ids)
        // 오늘 계획 조회도 보므로 같은 단계의 여정 계정을 쓴다. 이전 사다리 계정은 조회 때 첫 여정으로 바뀐다(FR-043).
        sample = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 54, clock, account.userId).asJourneyAccount()
    }

    @After
    fun tearDown() = account.close()

    @Test
    fun `네 번째 도전 통과를 저장하면 관찰 중인 계획은 승급한 4대3과 다음 기록 유지를 내보낸다`() =
        runTest {
            seedCompletedWeek(backgroundScope)
            val run = stageRun(104)
            store(run)
            todayReader().observe().test {
                val before = awaitItem()
                assertEquals(StageReadiness.READY, before.readiness)
                assertEquals(5, before.currentStageNumber)
                assertEquals(3, before.completedRuns)
                assertEquals(RunSlotKind.MAINTENANCE, before.defaultKind)
                val previousOutbox = account.outbox()

                scan(backgroundScope)

                val after = awaitItem()
                assertEquals(StageReadiness.READY, after.readiness)
                assertEquals(6, after.currentStageNumber)
                assertEquals(4, after.completedRuns)
                assertEquals(3, after.weeklyFrequency)
                assertEquals(5, after.nextSlotIndex)
                assertEquals(RunSlotKind.MAINTENANCE, after.defaultKind)
                assertEquals(RunSelection(RunSlotKind.MAINTENANCE), after.defaultSelection)
                assertEquals(calculator.stepAt(sample.stageLadders.single(), 6)!!.maintenanceGoal, after.maintenance?.goal)
                assertTrue(after.version > before.version)
                assertEquals(Judgement(JudgementStatus.PASSED, clock.now(), true, true), stored(run.id).judgement)
                assertEquals(6, state()!!.currentStageNumber)
                assertEquals(4, state()!!.weeklyCompletedRuns)
                assertEquals(setOf(101, 102, 103, 104).map(RunFixtures::runId).toSet(), guide(week)!!.recognizedRunIds)
                assertEquals(4, guide(week)!!.completedRuns)
                assertPreserved(run)
                assertEquals(1, judgementWrites(run.id))
                val writes = account.outbox().filter { row -> previousOutbox.none { it.mutationId == row.mutationId } }
                assertEquals(2, writes.size)
                assertEquals(setOf(OutboxKind.RUN, OutboxKind.FOUNDATION), writes.map { it.kind }.toSet())

                val saved = snapshot(run.id)
                clock.advance(Duration.ofMinutes(1))
                scan(backgroundScope)
                assertSuccess(repository.finalizeJudgement(run.id, StageDecision(Judgement.initial(), stageState = null)))
                assertEquals(saved, snapshot(run.id))
                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `완료한 네 번째 도전에 실패해도 횟수를 유지하고 다섯 번째 통과는 즉시 승급한다`() =
        runTest {
            seedCompletedWeek(backgroundScope)
            val base = stageRun(104)
            val failed = base.copy(report = base.report!!.copy(passed = false))
            store(failed)
            scan(backgroundScope)
            assertEquals(Judgement(JudgementStatus.FAILED, clock.now(), false, true), stored(failed.id).judgement)
            assertEquals(5, state()!!.currentStageNumber)
            assertEquals(4, guide(week)!!.completedRuns)
            assertEquals(4, state()!!.weeklyCompletedRuns)

            val retry = stageRun(105)
            store(retry)
            scan(backgroundScope)
            assertEquals(Judgement(JudgementStatus.PASSED, clock.now(), true, true), stored(retry.id).judgement)
            assertEquals(6, state()!!.currentStageNumber)
            assertEquals(5, state()!!.weeklyCompletedRuns)
            assertEquals(setOf(101, 102, 103, 104, 105).map(RunFixtures::runId).toSet(), guide(week)!!.recognizedRunIds)
            assertPreserved(failed)
            assertPreserved(retry)
        }

    @Test
    fun `완료한 추가 기록 유지는 report 없이도 네 번째로 세고 승급하지 않는다`() =
        runTest {
            seedCompletedWeek(backgroundScope)
            val run = stageRun(104, RunKind.MAINTENANCE).copy(report = null)
            store(run)
            scan(backgroundScope)
            assertEquals(Judgement(JudgementStatus.NOT_APPLICABLE, clock.now(), false, true), stored(run.id).judgement)
            assertEquals(5, state()!!.currentStageNumber)
            assertEquals(4, state()!!.weeklyCompletedRuns)
            assertEquals(4, guide(week)!!.completedRuns)
            assertTrue(run.id in guide(week)!!.recognizedRunIds)
            assertPreserved(run)
        }

    @Test
    fun `첫 측정은 스테이지 없이 확정하며 기존 비대상 측정 판정도 다시 쓰지 않는다`() =
        runTest {
            val run = assessment(110)
            store(run)
            scan(backgroundScope)
            assertEquals(Judgement(JudgementStatus.NOT_APPLICABLE, clock.now(), false, false), stored(run.id).judgement)
            assertNull(state())
            assertNull(guide(week))
            assertNull(account.db.stageRuleCursorDao().get(account.userId.toString()))
            assertEquals(listOf(OutboxKind.RUN), account.outbox().map { it.kind })
            assertPreserved(run)
            assertMeasurementReplay(run.id, backgroundScope)
        }

    @Test
    fun `스테이지가 있는 재측정도 완료 수 사다리와 기존 기록을 바꾸지 않는다`() =
        runTest {
            seedCompletedWeek(backgroundScope)
            val beforeState = state()
            val beforeGuide = guide(week)
            val beforeLadders = account.db.stageLadderDao().list(account.userId.toString())
            val beforeCursor = account.db.stageRuleCursorDao().get(account.userId.toString())
            val beforeRuns = (101..103).map { account.db.runDao().getAggregate(RunFixtures.runId(it).toString()) }
            val beforeOutbox = account.outbox()
            val run = assessment(110)
            store(run)
            scan(backgroundScope)
            assertEquals(Judgement(JudgementStatus.NOT_APPLICABLE, clock.now(), false, false), stored(run.id).judgement)
            assertEquals(beforeState, state())
            assertEquals(beforeGuide, guide(week))
            assertEquals(beforeLadders, account.db.stageLadderDao().list(account.userId.toString()))
            assertEquals(beforeCursor, account.db.stageRuleCursorDao().get(account.userId.toString()))
            assertEquals(beforeRuns, (101..103).map { account.db.runDao().getAggregate(RunFixtures.runId(it).toString()) })
            assertEquals(beforeOutbox, account.outbox().filter { it.entityId != run.id.toString() })
            assertEquals(1, judgementWrites(run.id))
            assertPreserved(run)
            assertMeasurementReplay(run.id, backgroundScope)

            val existing = sample.runs.single { it.kind == RunKind.ASSESSMENT }
            assertEquals(JudgementStatus.NOT_APPLICABLE, existing.judgement.status)
            store(existing)
            assertMeasurementReplay(existing.id, backgroundScope)
            assertEquals(existing, stored(existing.id))
            assertEquals(beforeState, state())
            assertEquals(beforeGuide, guide(week))
        }

    @Test
    fun `명시적 미완료인 추가 유지와 도전은 목표량과 통과 report가 있어도 세거나 승급하지 않는다`() =
        runTest {
            seedCompletedWeek(backgroundScope)
            val beforeState = state()
            val beforeGuide = guide(week)
            for ((index, kind) in listOf(RunKind.MAINTENANCE, RunKind.CHALLENGE).withIndex()) {
                val base = stageRun(110 + index, kind)
                val run = base.copy(tracking = base.tracking.copy(completed = false, trackingEndReason = TrackingEndReason.APP_EXIT))
                store(run)
                scan(backgroundScope)
                val expected = if (kind == RunKind.CHALLENGE) JudgementStatus.FAILED else JudgementStatus.NOT_APPLICABLE
                assertEquals(Judgement(expected, clock.now(), false, false), stored(run.id).judgement)
                assertEquals(beforeState, state())
                assertEquals(beforeGuide, guide(week))
                assertFalse(run.id in guide(week)!!.recognizedRunIds)
                assertPreserved(run)
                assertEquals(1, judgementWrites(run.id))
            }
        }

    @Test
    fun `늦게 확정한 네 번째 도전은 시작한 주만 세고 현재 주 완료 수를 늘리지 않는다`() =
        runTest {
            seedCompletedWeek(backgroundScope)
            val run = stageRun(104)
            store(run)
            clock.advance(Duration.ofDays(7))
            val currentWeek = week.plusWeeks(1)
            val before = todayReader().observe().first()
            assertEquals(0, before.completedRuns)
            val currentGuide = guide(currentWeek)

            scan(backgroundScope)

            assertEquals(Judgement(JudgementStatus.PASSED, clock.now(), true, true), stored(run.id).judgement)
            assertEquals(4, guide(week)!!.completedRuns)
            assertTrue(run.id in guide(week)!!.recognizedRunIds)
            assertEquals(currentGuide, guide(currentWeek))
            assertEquals(6, state()!!.currentStageNumber)
            assertEquals(clock.now(), state()!!.reachedAt)
            assertEquals(currentWeek, state()!!.belongingWeek)
            assertEquals(0, state()!!.weeklyCompletedRuns)
            val after = todayReader().observe().first()
            assertEquals(6, after.currentStageNumber)
            assertEquals(0, after.completedRuns)
            assertEquals(3, after.weeklyFrequency)
            assertPreserved(run)
            val saved = snapshot(run.id)
            scan(backgroundScope)
            assertSuccess(repository.finalizeJudgement(run.id, StageDecision(Judgement.initial(), stageState = null)))
            assertEquals(saved, snapshot(run.id))
        }

    private suspend fun seedCompletedWeek(scope: CoroutineScope) {
        account.db.withTransaction {
            account.db.userProfileDao().upsert(sample.profile.toEntity(null, null))
            account.db.stageDao().upsertMeasurements(sample.measurements.map { it.toEntity() })
            account.db.stageDao().upsertReservations(sample.ladderReservations.map { it.toEntity() })
            account.db.stageLadderDao().insert(sample.stageLadders.single().toEntity())
            account.db.journeyDao().upsertJourneys(sample.journeys.map { it.toEntity() })
            account.db.weeklyRunGuideDao().merge(sample.weeklyRunGuides.single().toEntity())
            account.db.stageDao().upsertStage(sample.stageState!!.toEntity())
            for (number in 101..103) {
                store(stageRun(number, RunKind.MAINTENANCE, clock.now().minusSeconds((104L - number) * 7_200 + 7_200)))
            }
        }
        scan(scope)
        assertEquals(3, guide(week)!!.completedRuns)
        assertEquals(3, state()!!.weeklyCompletedRuns)
        assertEquals(5, state()!!.currentStageNumber)
    }

    private suspend fun scan(scope: CoroutineScope) {
        val result = JudgementApplier(account.databases, engine, repository, clock, scope).scanOnce()
        assertFalse("판정 저장이 재시도 상태로 남으면 안 된다: $result", result.retryRequired)
    }

    private fun todayReader() =
        ObserveTodayRunPlan(
            account.databases,
            clock,
            engine,
            OutboxWriter(ids),
            ClockTicker(ApplicationProvider.getApplicationContext<Context>(), clock) { awaitCancellation() },
        )

    private fun assessment(number: Int): RunRecord =
        RunFixtures.freshAssessmentRun(RunFixtures.runId(number), clock.now().minusSeconds(7_200)).let {
            it.copy(userId = account.userId, tracking = it.tracking.copy(endedAt = clock.now().minusSeconds(1)))
        }

    private fun stageRun(
        number: Int,
        kind: RunKind = RunKind.CHALLENGE,
        startedAt: Instant = clock.now().minusSeconds(7_200),
    ): RunRecord {
        val base = RunFixtures.freshAssessmentRun(RunFixtures.runId(number), startedAt)
        val state = sample.stageState!!
        val ladder = sample.stageLadders.single()
        val target = state.currentStageNumber + if (kind == RunKind.CHALLENGE) 1 else 0
        val step = calculator.stepAt(ladder, target)!!
        return base.copy(
            userId = account.userId,
            kind = kind,
            goalSnapshot = GoalSnapshot(GoalSnapshotKind.STAGE, step.maintenanceGoal, ladder.id, target, null, null),
            start =
                base.start.copy(
                    axis = ladder.axis,
                    targetDistanceMeters = ladder.targetDistanceMeters,
                    ladderId = ladder.id,
                    // 여정 표본이면 001 1.6.0 RunStart 여정도 채운다.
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
                    endedAt = startedAt.plusSeconds(3_600),
                    elapsedMs = 3_600_000,
                    movingMs = 3_600_000,
                    maxContinuousMovingMs = 3_600_000,
                    durationGoalAchieved = true,
                    distanceMeters = 6_000.0,
                    averagePaceSecPerKm = 600.0,
                    completed = true,
                    trackingEndReason = TrackingEndReason.GOAL,
                ),
            report =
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
                ),
        )
    }

    private suspend fun assertMeasurementReplay(
        id: Id,
        scope: CoroutineScope,
    ) {
        val saved = snapshot(id)
        assertNull(stored(id).tracking.completed)
        scan(scope)
        assertSuccess(repository.finalizeJudgement(id, StageDecision(Judgement.initial(), stageState = null)))
        assertEquals(saved, snapshot(id))
    }

    private suspend fun store(run: RunRecord) {
        assertTrue("유효한 fixture여야 한다: ${run.validate()}", run.validate() is DomainResult.Success)
        account.db.runDao().upsertAggregate(run.toAggregate())
    }

    private suspend fun stored(id: Id) =
        account.db
            .runDao()
            .getAggregate(id.toString())!!
            .toDomain()

    private suspend fun state() =
        account.db
            .stageDao()
            .getStage(account.userId.toString())
            ?.toDomain()

    private suspend fun guide(weekStart: LocalDate) =
        account.db
            .weeklyRunGuideDao()
            .get(account.userId.toString(), weekStart)
            ?.toDomain()

    private suspend fun judgementWrites(id: Id) = account.outbox().count { it.entityId == id.toString() && it.section == "judgement" }

    private suspend fun assertPreserved(run: RunRecord) {
        val actual = stored(run.id)
        assertEquals(run, actual.copy(judgement = run.judgement, syncState = run.syncState))
    }

    private fun assertSuccess(result: DomainResult<Unit>) = assertEquals(DomainResult.Success(Unit), result)

    private suspend fun snapshot(id: Id): List<Any?> =
        listOf(
            account.db.runDao().getAggregate(id.toString()),
            account.db.stageDao().getStage(account.userId.toString()),
            account.db.stageLadderDao().list(account.userId.toString()),
            account.db
                .weeklyRunGuideDao()
                .observeRange(account.userId.toString(), week, week.plusWeeks(1))
                .first(),
            account.db.stageRuleCursorDao().get(account.userId.toString()),
            account.outbox(),
        )
}
