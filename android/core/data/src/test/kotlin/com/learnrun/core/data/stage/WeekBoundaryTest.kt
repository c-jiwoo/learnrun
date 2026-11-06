package com.learnrun.core.data.stage

import android.content.Context
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.ProfileRepositoryImpl
import com.learnrun.core.data.repository.RepositoryFixtures
import com.learnrun.core.data.repository.RunCompletionNotifier
import com.learnrun.core.data.repository.RunRepositoryImpl
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.data.stage.usecase.ObserveTodayRunPlan
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.GoalChangeStatus
import com.learnrun.core.domain.model.GoalChangeValue
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.port.GoalChangeInput
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.tracking.CompletionEvaluator
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WeekBoundaryTest {
    private lateinit var account: TestAccount
    private lateinit var clock: FixedClock
    private lateinit var stages: StageRepositoryImpl
    private lateinit var runs: RunRepositoryImpl
    private lateinit var profiles: ProfileRepositoryImpl
    private lateinit var plans: ObserveTodayRunPlan
    private lateinit var guides: WeeklyRunGuideRepositoryImpl
    private lateinit var progress: WeeklyProgressReaderImpl
    private val engine = StageRuleEngineImpl()
    private val week = LocalDate.of(2026, 10, 19)

    @Before
    fun setUp() {
        account = TestAccount.open()
        clock = FixedClock(Instant.parse("2026-10-19T00:00:00Z"), RunFixtures.SEOUL)
        val ids = SeededIdGenerator(86)
        val outbox = OutboxWriter(ids)
        stages = StageRepositoryImpl(account.databases, outbox, clock, engine, ids)
        runs = RunRepositoryImpl(account.databases, outbox, clock, ids, RunCompletionNotifier(), account.consents(outbox, clock, ids))
        profiles = ProfileRepositoryImpl(account.databases, outbox, clock, ids)
        val context = ApplicationProvider.getApplicationContext<Context>()
        plans = ObserveTodayRunPlan(account.databases, clock, engine, outbox, ClockTicker(context, clock) { awaitCancellation() })
        guides = WeeklyRunGuideRepositoryImpl(account.databases)
        progress = WeeklyProgressReaderImpl(account.databases, clock)
    }

    @After
    fun tearDown() = account.close()

    @Test
    fun `일요일 출발 도전은 월요일 종료해도 지난주에 세고 판정 시각에 승급한다`() =
        runTest {
            seed()
            moveTo("2026-10-25T14:50:00Z") // 서울 일요일 23:50
            val id = start(RunKind.CHALLENGE)
            val before = stored(id)
            assertEquals(week, before.start.belongingWeek)
            assertEquals(LocalDate.of(2026, 10, 25), before.start.localDate)
            assertEquals(RunFixtures.SEOUL, before.start.zoneId)
            assertEquals(5, before.start.currentStageNumber)
            assertEquals(6, before.start.challengeStageNumber)

            moveTo("2026-10-25T15:20:00Z") // 서울 월요일 00:20
            val monday = plans().first()
            assertEquals(week.plusWeeks(1), monday.weekStart)
            assertEquals(0, monday.completedRuns)
            assertEquals(5, monday.currentStageNumber)
            finish(id)
            assertEquals(clock.now(), stored(id).endedAt)
            assertEquals(JudgementStatus.PENDING, stored(id).judgement.status)
            assertEquals(5, stages.observe().first()!!.currentStageNumber)
            clock.advance(Duration.ofMinutes(5)) // report 확정은 종료보다 늦게 도착한다.
            judge(id)

            val saved = stored(id)
            assertEquals(before.start, saved.start)
            assertEquals(before.goalSnapshot, saved.goalSnapshot)
            assertEquals(true, saved.tracking.completed)
            assertEquals(JudgementStatus.PASSED, saved.judgement.status)
            assertEquals(true, saved.judgement.stageRunRecognized)
            assertTrue(saved.judgement.promotionApplied)
            assertEquals(clock.now(), saved.judgement.finalizedAt)
            val state = stages.observe().first()!!
            assertEquals(6, state.currentStageNumber)
            assertEquals(clock.now(), state.reachedAt)
            assertEquals(week.plusWeeks(1), state.belongingWeek)
            assertEquals(0, state.weeklyCompletedRuns)
            assertEquals(setOf(id), guides.observe(week).first()!!.recognizedRunIds)
            assertEquals(1, guides.observe(week).first()!!.completedRuns)
            assertTrue(
                guides
                    .observe(week.plusWeeks(1))
                    .first()!!
                    .recognizedRunIds
                    .isEmpty(),
            )
            assertEquals(listOf(id), progress.completedRuns(week).map { it.runId })
            val today = plans().first()
            assertEquals(6, today.currentStageNumber)
            assertEquals(0, today.completedRuns)
            assertEquals(3, today.weeklyFrequency)
            assertEquals(state.maintenanceGoal, today.maintenance!!.goal)
            assertEquals(0, progress.observeThisWeek().first()!!.completedRuns)
        }

    @Test
    fun `수요일 빈도 변경 예약은 이번 주 3회와 완료 기록을 보존하고 월요일부터 4회다`() =
        runTest {
            seed()
            moveTo("2026-10-21T00:00:00Z")
            val id = start(RunKind.MAINTENANCE)
            clock.advance(Duration.ofMinutes(30))
            finish(id)
            judge(id)
            val saved = stored(id)
            val oldGuide = guides.observe(week).first()!!
            assertEquals(3, oldGuide.weeklyFrequency)
            assertEquals(setOf(id), oldGuide.recognizedRunIds)
            val reservation = profiles.reserveChange(GoalChangeInput(GoalChangeValue.WeeklyFrequency(4))).success()
            assertEquals(GoalChangeValue.WeeklyFrequency(3), reservation.previousValue)
            assertEquals(week.plusWeeks(1), reservation.effectiveOn)
            assertEquals(GoalChangeStatus.PENDING, reservation.status)
            assertEquals(3, profiles.observe().first().weeklyFrequency)
            val wednesday = plans().first()
            assertEquals(3, wednesday.weeklyFrequency)
            assertEquals(1, wednesday.completedRuns)
            assertEquals(oldGuide, guides.observe(week).first())

            moveTo("2026-10-25T14:59:59Z")
            assertEquals(3, plans().first().weeklyFrequency)
            assertEquals(
                GoalChangeStatus.PENDING,
                account.db
                    .goalChangeReservationDao()
                    .get(reservation.id.toString())!!
                    .status,
            )
            moveTo("2026-10-25T15:00:00Z")
            val monday = plans().first()
            assertEquals(week.plusWeeks(1), monday.weekStart)
            assertEquals(4, monday.weeklyFrequency)
            assertEquals(0, monday.completedRuns)
            assertEquals(5, monday.currentStageNumber)
            assertEquals(4, profiles.observe().first().weeklyFrequency)
            val applied = account.db.goalChangeReservationDao().get(reservation.id.toString())!!
            assertEquals(GoalChangeStatus.APPLIED, applied.status)
            assertEquals(clock.now(), applied.appliedAt)
            val newGuide = guides.observe(week.plusWeeks(1)).first()!!
            assertEquals(4, newGuide.weeklyFrequency)
            assertEquals(
                listOf(RunSlotKind.MAINTENANCE, RunSlotKind.MAINTENANCE, RunSlotKind.MAINTENANCE, RunSlotKind.CHALLENGE),
                newGuide.slotKinds,
            )
            assertTrue(newGuide.recognizedRunIds.isEmpty())
            assertEquals(oldGuide, guides.observe(week).first())
            assertEquals(saved, stored(id))
            assertEquals(3, progress.frequencyAt(week))
            assertEquals(4, progress.frequencyAt(week.plusWeeks(1)))
            assertEquals(listOf(id), progress.completedRuns(week).map { it.runId })
            assertEquals(monday, plans().first())
        }

    @Test
    fun `서울 월요일 출발 뒤 LA로 바꿔도 기록 소속 주는 보존하고 현재 주만 다시 계산한다`() =
        runTest {
            seed()
            moveTo("2026-10-25T15:20:00Z") // 서울 월요일, LA 일요일
            val id = start(RunKind.CHALLENGE)
            val before = stored(id)
            assertEquals(week.plusWeeks(1), before.start.belongingWeek)
            assertEquals(LocalDate.of(2026, 10, 26), before.start.localDate)
            assertEquals(week.plusWeeks(1), plans().first().weekStart)
            clock.moveTo(ZoneId.of("America/Los_Angeles"))
            val local = plans().first()
            assertEquals(week, local.weekStart)
            assertEquals(0, local.completedRuns)
            assertEquals(before, stored(id))
            clock.advance(Duration.ofMinutes(30))
            finish(id)
            judge(id)
            val saved = stored(id)
            assertEquals(before.start, saved.start)
            assertEquals(RunFixtures.SEOUL, saved.start.zoneId)
            assertEquals(before.goalSnapshot, saved.goalSnapshot)
            assertTrue(saved.judgement.promotionApplied)
            assertEquals(setOf(id), guides.observe(week.plusWeeks(1)).first()!!.recognizedRunIds)
            assertTrue(
                guides
                    .observe(week)
                    .first()!!
                    .recognizedRunIds
                    .isEmpty(),
            )
            assertEquals(listOf(id), progress.completedRuns(week.plusWeeks(1)).map { it.runId })
            val today = plans().first()
            assertEquals(week, today.weekStart)
            assertEquals(0, today.completedRuns)
            assertEquals(6, today.currentStageNumber)
            assertEquals(week, progress.observeThisWeek().first()!!.weekStart)
            val next = stored(start(RunKind.MAINTENANCE))
            assertEquals(ZoneId.of("America/Los_Angeles"), next.start.zoneId)
            assertEquals(LocalDate.of(2026, 10, 25), next.start.localDate)
            assertEquals(week, next.start.belongingWeek)
            assertEquals(6, next.start.currentStageNumber)
            assertEquals(saved, stored(id))
        }

    private suspend fun seed() {
        val sample = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 86, clock, account.userId).asJourneyAccount()
        account.db.withTransaction {
            account.db.userProfileDao().upsert(sample.profile.toEntity(null, null))
            account.db.stageDao().upsertMeasurements(sample.measurements.map { it.toEntity() })
            account.db.stageDao().upsertReservations(sample.ladderReservations.map { it.toEntity() })
            sample.runs.forEach { account.db.runDao().upsertAggregate(it.toAggregate()) }
            sample.stageLadders.forEach { account.db.stageLadderDao().insert(it.toEntity()) }
            account.db.journeyDao().upsertJourneys(sample.journeys.map { it.toEntity() })
            sample.weeklyRunGuides.forEach { account.db.weeklyRunGuideDao().merge(it.toEntity()) }
            account.db.stageDao().upsertStage(sample.stageState!!.toEntity())
        }
        assertEquals(StageReadiness.READY, plans().first().readiness)
    }

    private suspend fun start(kind: RunKind): Id {
        val id = RunFixtures.runId(if (kind == RunKind.CHALLENGE) 860 else 861)
        val selection = RunSelection(if (kind == RunKind.CHALLENGE) RunSlotKind.CHALLENGE else RunSlotKind.MAINTENANCE)
        val request = RepositoryFixtures.maintenanceStart(id, clock.now()).copy(kind = kind, selection = selection)
        val snapshot = stages.prepareStart(request).success()
        assertEquals(id, runs.start(request.copy(startSnapshot = snapshot)).success())
        return id
    }

    private suspend fun finish(id: Id) {
        val run = stored(id)
        val elapsed = Duration.between(run.startedAt, clock.now()).toMillis()
        val goalMs = checkNotNull(checkNotNull(run.goalSnapshot.goal).durationMs)
        assertTrue(elapsed >= goalMs)
        val tracking =
            RepositoryFixtures.finished(run.startedAt).tracking.copy(
                endedAt = clock.now(),
                elapsedMs = elapsed,
                movingMs = elapsed,
                maxContinuousMovingMs = elapsed,
                durationGoalAchieved = true,
                distanceMeters = 4_500.0,
                averagePaceSecPerKm = 400.0,
                splits = emptyList(),
                completed = CompletionEvaluator.evaluate(run.kind, run.goalSnapshot, run.start.targetDistanceMeters, true, 4_500.0),
                goalCompletedAt = run.startedAt.plusMillis(goalMs),
            )
        assertEquals(DomainResult.Success(Unit), runs.finish(id, TrackingResult(tracking)))
    }

    private suspend fun judge(id: Id) {
        assertEquals(DomainResult.Success(Unit), runs.supplementReport(id, RepositoryFixtures.report()))
        val scan = JudgementApplier(account.databases, engine, stages, clock, CoroutineScope(currentCoroutineContext())).scanOnce()
        assertFalse(scan.retryRequired)
        assertFalse(stored(id).judgement.status == JudgementStatus.PENDING)
    }

    private suspend fun stored(id: Id) = runs.observe(id).first()!!

    private fun moveTo(instant: String) = clock.advance(Duration.between(clock.now(), Instant.parse(instant)))

    private fun <T> DomainResult<T>.success(): T {
        assertTrue("저장소 호출 실패: $this", this is DomainResult.Success)
        return (this as DomainResult.Success).value
    }
}
