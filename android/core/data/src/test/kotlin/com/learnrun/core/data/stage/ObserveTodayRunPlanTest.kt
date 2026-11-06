package com.learnrun.core.data.stage

import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteException
import android.os.Looper
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.onboarding.toEntity
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.data.stage.usecase.ObserveTodayRunPlan
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.common.isSuccess
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.JourneyEndReason
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.JourneyStartBasis
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.onboarding.OnboardingProgress
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.core.domain.port.StageRuleEngine
import com.learnrun.core.domain.port.StartDecision
import com.learnrun.core.domain.stage.JourneyLadderInput
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.TodayRunPlanReader
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import com.learnrun.core.domain.stage.model.ChallengeAvailability
import com.learnrun.core.domain.stage.model.JourneySummary
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageLadder
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.StageSelection
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.core.domain.stage.model.WeeklyPreparationContext
import com.learnrun.core.domain.stage.usecase.ResolveRunSelection
import com.learnrun.core.fixtures.SampleBundle
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ObserveTodayRunPlanTest {
    private lateinit var account: TestAccount
    private lateinit var clock: FixedClock
    private lateinit var reader: ObserveTodayRunPlan
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val midnight = Channel<Unit>(Channel.UNLIMITED)
    private val evaluations = Channel<Instant>(Channel.UNLIMITED)
    private val now = Instant.parse("2026-10-19T00:00:00Z")
    private val week = LocalDate.of(2026, 10, 19)

    @Before
    fun setUp() {
        account = TestAccount.open()
        clock = FixedClock(now, RunFixtures.SEOUL)
        val rules = StageRuleEngineImpl()
        val engine =
            object : StageRuleEngine by rules {
                override fun prepare(
                    state: StageState?,
                    reservations: List<LadderReservation>,
                    clock: Clock,
                    weekly: WeeklyPreparationContext,
                ): StartDecision = rules.prepare(state, reservations, clock, weekly).also { evaluations.trySend(clock.now()) }
            }
        reader = readerWith(engine)
    }

    private fun readerWith(engine: StageRuleEngine) =
        ObserveTodayRunPlan(
            account.databases,
            clock,
            engine,
            OutboxWriter(SeededIdGenerator(29)),
            ClockTicker(context, clock) { midnight.receive() },
        )

    @After
    fun tearDown() = account.close()

    @Test
    fun reusesRestoredGoalChangeLadderWithoutOverwritingItsMetadata() =
        runTest {
            val sample = seed()
            val before = account.db.stageDao().getStage(account.userId.toString())!!
            account.db.userProfileDao().upsert(
                sample.profile
                    .copy(axis = Axis.DISTANCE, goal = Goal(Axis.DISTANCE, distanceMeters = 5_000.0), targetDistanceMeters = null)
                    .toEntity(null, null),
            )
            val applied = reader().first()
            val ladder = account.db.stageLadderDao().get(applied.ladderId.toString())!!
            val history =
                account.db
                    .stageDao()
                    .observeHistory(account.userId.toString())
                    .first()
            val restored = ladder.copy(revision = 7, updatedAt = now.plusSeconds(30))
            account.db.withTransaction {
                account.db.stageLadderDao().restore(restored)
                account.db.stageDao().upsertStage(before)
            }
            clock.advance(Duration.ofMinutes(10))

            val recovered = reader().first()

            assertEquals(StageReadiness.READY, recovered.readiness)
            assertEquals(applied.ladderId, recovered.ladderId)
            assertEquals(Axis.DISTANCE, recovered.axis)
            assertEquals(restored, account.db.stageLadderDao().get(applied.ladderId.toString()))
            assertEquals(
                history,
                account.db
                    .stageDao()
                    .observeHistory(account.userId.toString())
                    .first(),
            )
            assertEquals(
                ladder.appliedAt,
                account.db
                    .stageDao()
                    .getStage(account.userId.toString())!!
                    .reachedAt,
            )
            assertEquals(recovered, reader().first())
        }

    @Test
    fun rejectsRestoredGoalChangeLadderWithDifferentImmutableContents() =
        runTest {
            val sample = seed()
            val before = account.db.stageDao().getStage(account.userId.toString())!!
            account.db.userProfileDao().upsert(
                sample.profile
                    .copy(axis = Axis.DISTANCE, goal = Goal(Axis.DISTANCE, distanceMeters = 5_000.0), targetDistanceMeters = null)
                    .toEntity(null, null),
            )
            val applied = reader().first()
            val ladder = account.db.stageLadderDao().get(applied.ladderId.toString())!!
            val conflict = ladder.copy(basisRunId = RunFixtures.runId(999).toString())
            account.db.withTransaction {
                account.db.stageLadderDao().restore(conflict)
                account.db.stageDao().upsertStage(before)
            }
            val outbox = account.outbox()

            val failure = runCatching { reader().first() }.exceptionOrNull()

            assertTrue(failure is IllegalStateException)
            assertTrue(failure!!.message.orEmpty().contains("STAGE_LADDER_CONFLICT"))
            assertEquals(conflict, account.db.stageLadderDao().get(applied.ladderId.toString()))
            assertEquals(before, account.db.stageDao().getStage(account.userId.toString()))
            assertEquals(outbox, account.outbox())
        }

    @Test
    fun recoversWhenOnlyGoalChangeLadderArrivedBeforeFoundationHistory() =
        runTest {
            val sample = seed()
            val before = account.db.stageDao().getStage(account.userId.toString())!!
            account.db.userProfileDao().upsert(
                sample.profile
                    .copy(axis = Axis.DISTANCE, goal = Goal(Axis.DISTANCE, distanceMeters = 5_000.0), targetDistanceMeters = null)
                    .toEntity(null, null),
            )
            val applied = reader().first()
            val ladder = account.db.stageLadderDao().get(applied.ladderId.toString())!!
            account.db.withTransaction {
                account.db.openHelper.writableDatabase.execSQL(
                    "DELETE FROM ladder_replacement_history WHERE new_ladder_id = ?",
                    arrayOf(applied.ladderId.toString()),
                )
                account.db.stageDao().upsertStage(before)
            }
            clock.advance(Duration.ofMinutes(10))

            assertEquals(applied.ladderId, reader().first().ladderId)
            val history =
                account.db
                    .stageDao()
                    .observeHistory(account.userId.toString())
                    .first()
                    .single { it.newLadderId == applied.ladderId.toString() }
            assertEquals(ladder.appliedAt, history.appliedAt)
            assertTrue(!history.selectedAt.isAfter(history.appliedAt))
        }

    @Test
    fun rejectsConflictingRestoredHistoryWithoutChangingStoredData() =
        runTest {
            val sample = seed()
            val before = account.db.stageDao().getStage(account.userId.toString())!!
            account.db.userProfileDao().upsert(
                sample.profile
                    .copy(
                        axis = Axis.DISTANCE,
                        goal = Goal(Axis.DISTANCE, distanceMeters = 5_000.0),
                        targetDistanceMeters = null,
                    ).toEntity(null, null),
            )
            val applied = reader().first()
            val ladder = account.db.stageLadderDao().get(applied.ladderId.toString())!!
            account.db.withTransaction {
                account.db.openHelper.writableDatabase.execSQL(
                    "UPDATE ladder_replacement_history SET reference_run_id = ? WHERE new_ladder_id = ?",
                    arrayOf(RunFixtures.runId(999).toString(), applied.ladderId.toString()),
                )
                account.db.stageDao().upsertStage(before)
            }
            val history =
                account.db
                    .stageDao()
                    .observeHistory(account.userId.toString())
                    .first()
            val outbox = account.outbox()
            val failure = runCatching { reader().first() }.exceptionOrNull()
            assertEquals(
                DomainError.Validation("STAGE_LADDER_CONFLICT"),
                (failure as com.learnrun.core.domain.stage.TodayRunPlanReadException).error,
            )
            assertEquals(ladder, account.db.stageLadderDao().get(applied.ladderId.toString()))
            assertEquals(
                history,
                account.db
                    .stageDao()
                    .observeHistory(account.userId.toString())
                    .first(),
            )
            assertEquals(before, account.db.stageDao().getStage(account.userId.toString()))
            assertEquals(outbox, account.outbox())
        }

    @Test
    fun rejectsFutureAppliedLadderWithoutChangingStoredData() =
        runTest {
            val sample = seed()
            val before = account.db.stageDao().getStage(account.userId.toString())!!
            account.db.userProfileDao().upsert(
                sample.profile
                    .copy(
                        axis = Axis.DISTANCE,
                        goal = Goal(Axis.DISTANCE, distanceMeters = 5_000.0),
                        targetDistanceMeters = null,
                    ).toEntity(null, null),
            )
            val applied = reader().first()
            val future =
                account.db
                    .stageLadderDao()
                    .get(applied.ladderId.toString())!!
                    .copy(appliedAt = now.plusSeconds(60))
            account.db.withTransaction {
                account.db.stageLadderDao().restore(future)
                account.db.stageDao().upsertStage(before)
            }
            val history =
                account.db
                    .stageDao()
                    .observeHistory(account.userId.toString())
                    .first()
            val outbox = account.outbox()
            val failure = runCatching { reader().first() }.exceptionOrNull()
            assertEquals(
                DomainError.Validation("STAGE_LADDER_CONFLICT"),
                (failure as com.learnrun.core.domain.stage.TodayRunPlanReadException).error,
            )
            assertEquals(future, account.db.stageLadderDao().get(applied.ladderId.toString()))
            assertEquals(
                history,
                account.db
                    .stageDao()
                    .observeHistory(account.userId.toString())
                    .first(),
            )
            assertEquals(before, account.db.stageDao().getStage(account.userId.toString()))
            assertEquals(outbox, account.outbox())
        }

    @Test
    fun `제안 조회는 노출을 저장하지 않고 표시 후에만 사라지며 다음 주에는 다시 평가한다`() =
        runTest {
            val sample = seed()
            val state = sample.stageState!!.copy(reachedAt = now.minus(Duration.ofDays(21)))
            account.db.stageDao().upsertStage(state.toEntity())
            reader().test {
                val displayed = awaitItem()
                assertTrue(displayed.lowerStageSuggestion)
                repeat(2) { assertEquals(displayed, reader().first()) }
                val guide = account.db.weeklyRunGuideDao().get(account.userId.toString(), week)!!
                assertNull(guide.guide.lowerStageSuggestedAt)
                val storedState = account.db.stageDao().getStage(account.userId.toString())
                val outbox = account.outbox()
                assertEquals(
                    DomainResult.Success(Unit),
                    LowerStageSuggestionMarkerImpl(account.databases, clock).markShown(
                        displayed.ladderId!!,
                        displayed.currentStageNumber!!,
                        displayed.weekStart!!,
                    ),
                )
                val marked = awaitItem()
                assertFalse(marked.lowerStageSuggestion)
                assertEquals(displayed.copy(version = marked.version, lowerStageSuggestion = false), marked)
                assertEquals(storedState, account.db.stageDao().getStage(account.userId.toString()))
                assertEquals(outbox, account.outbox())
                clock.advance(Duration.ofDays(7))
                midnight.send(Unit)
                val next = awaitItem()
                assertTrue(next.lowerStageSuggestion)
                assertEquals(week.plusWeeks(1), next.weekStart)
                assertNull(
                    account.db
                        .weeklyRunGuideDao()
                        .get(account.userId.toString(), next.weekStart!!)!!
                        .guide.lowerStageSuggestedAt,
                )
                assertEquals(
                    now,
                    account.db
                        .weeklyRunGuideDao()
                        .get(account.userId.toString(), week)!!
                        .guide.lowerStageSuggestedAt,
                )
                val step = LadderCalculator().stepAt(sample.stageLadders.single(), 6)!!
                account.db.stageDao().upsertStage(
                    state
                        .copy(
                            currentStageNumber = 6,
                            reachedAt = clock.now(),
                            maintenanceGoal = step.maintenanceGoal,
                            challengeGoal = step.challengeGoal,
                            targetPace = step.paceRange,
                            belongingWeek = week.plusWeeks(1),
                        ).toEntity(),
                )
                val promoted = awaitItem()
                assertFalse(promoted.lowerStageSuggestion)
                assertEquals(6, promoted.currentStageNumber)
            }
        }

    @Test
    fun `제안 판단은 같은 트랜잭션의 준비된 상태와 고정 시계로 계산한다`() =
        runTest {
            val sample = seed()
            val oldState = sample.stageState!!.copy(reachedAt = now.minus(Duration.ofDays(21)))
            account.db.stageDao().upsertStage(oldState.toEntity())
            val rules = StageRuleEngineImpl()
            val preparing =
                object : StageRuleEngine by rules {
                    override fun prepare(
                        state: StageState?,
                        reservations: List<LadderReservation>,
                        clock: Clock,
                        weekly: WeeklyPreparationContext,
                    ): StartDecision =
                        rules.prepare(state, reservations, clock, weekly).let {
                            it.copy(stageState = it.stageState!!.copy(reachedAt = now))
                        }
                }
            assertFalse(readerWith(preparing)().first().lowerStageSuggestion)

            account.db.stageDao().upsertStage(oldState.toEntity())
            var moved = false
            val advancing =
                object : StageRuleEngine by rules {
                    override fun prepare(
                        state: StageState?,
                        reservations: List<LadderReservation>,
                        clock: Clock,
                        weekly: WeeklyPreparationContext,
                    ): StartDecision =
                        rules.prepare(state, reservations, clock, weekly).also {
                            if (!moved) {
                                this@ObserveTodayRunPlanTest.clock.advance(Duration.ofDays(7))
                                moved = true
                            }
                        }
                }
            val plan = readerWith(advancing)().first()
            assertEquals(week, plan.weekStart)
            assertTrue(plan.lowerStageSuggestion)
            assertNull(
                account.db
                    .weeklyRunGuideDao()
                    .get(account.userId.toString(), week)!!
                    .guide.lowerStageSuggestedAt,
            )
        }

    @Test
    fun `실제 3회 표본에서 0대3 유지와 2대3 도전을 일관된 현재 목표로 관찰한다`() =
        runTest {
            val sample = seed()
            val state = checkNotNull(sample.stageState)
            val port: TodayRunPlanReader = reader
            port.observe().test {
                val fresh = awaitItem()
                assertEquals(StageReadiness.READY, fresh.readiness)
                assertEquals(5, fresh.currentStageNumber)
                assertEquals(Axis.DURATION, fresh.axis)
                assertEquals(0, fresh.completedRuns)
                assertEquals(3, fresh.weeklyFrequency)
                assertEquals(1, fresh.nextSlotIndex)
                assertEquals(RunSlotKind.MAINTENANCE, fresh.defaultKind)
                assertEquals(RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Current), fresh.defaultSelection)
                val maintenance = checkNotNull(fresh.maintenance)
                assertEquals(state.maintenanceGoal, maintenance.goal)
                assertEquals(state.targetPace, maintenance.paceRange)
                assertEquals(1..5, fresh.selectableStages)
                val challenge = fresh.challenge as ChallengeAvailability.Available
                assertEquals(6, challenge.targetStage)
                assertEquals(state.challengeGoal, challenge.goal)
                // 2026-11-05: 현재 + 1부터 사다리 최고 단계까지 각 도전 대상의 실제 목표·페이스를 함께 낸다.
                val ladder = sample.stageLadders.single()
                assertEquals((6..ladder.maxStageNumber).toSet(), fresh.challengeTargets.keys)
                for ((number, target) in fresh.challengeTargets) {
                    val step = LadderCalculator().stepAt(ladder, number)!!
                    assertEquals(RunSlotKind.CHALLENGE, target.kind)
                    assertEquals(5, target.currentStageNumber)
                    assertEquals(5, target.selectedStageNumber)
                    assertEquals(number, target.challengeStageNumber)
                    assertEquals(step.maintenanceGoal, target.goal)
                    assertEquals(step.maintenanceGoal, target.challengeGoal)
                    assertEquals(step.paceRange, target.paceRange)
                }
                assertEquals(challenge.goal, fresh.challengeTargets.getValue(6).goal)
                assertEquals(
                    fresh.challengeTargets.getValue(8),
                    ResolveRunSelection()(fresh, RunSelection.challenge(8)).getOrNull(),
                )

                account.db.weeklyRunGuideDao().addRecognizedRuns(
                    account.userId.toString(),
                    week,
                    setOf(RunFixtures.runId(1).toString(), RunFixtures.runId(2).toString()),
                )
                val third = awaitItem()
                assertEquals(2, third.completedRuns)
                assertEquals(3, third.nextSlotIndex)
                assertEquals(RunSlotKind.CHALLENGE, third.defaultKind)
                assertEquals(StageSelection.Current, third.defaultSelection!!.stage)
                assertEquals(fresh.version + 1, third.version)
                assertEquals(
                    2,
                    account.db
                        .stageDao()
                        .getStage(account.userId.toString())!!
                        .weeklyCompletedRuns,
                )
                assertEquals(5, third.currentStageNumber)
            }
        }

    @Test
    fun `세 축의 낮은 목표는 같은 저장 사다리와 상태에서 관찰하고 프로필 목표로 역산하지 않는다`() =
        runTest {
            val sample = seed()
            val calculator = LadderCalculator()
            for (axis in listOf(Axis.DURATION, Axis.DISTANCE, Axis.RECORD)) {
                for (first in listOf(1, 31)) {
                    val ladder = storeLadder(sample, axis, first, first + 5)
                    val state = account.db.stageDao().getStage(account.userId.toString())
                    val plan = reader().first()
                    assertEquals(StageReadiness.READY, plan.readiness)
                    assertEquals(axis, plan.axis)
                    assertEquals(ladder.id, plan.ladderId)
                    assertEquals(first..first + 5, plan.selectableStages)
                    assertEquals((first until first + 5).toSet(), plan.lowerStageTargets.keys)
                    assertEquals(StageSelection.Current, plan.defaultSelection!!.stage)
                    assertEquals(first + 5, plan.maintenance!!.selectedStageNumber)
                    for ((number, target) in plan.lowerStageTargets) {
                        val step = calculator.stepAt(ladder, number)!!
                        assertEquals(step.maintenanceGoal, target.goal)
                        assertEquals(step.paceRange, target.paceRange)
                        assertEquals(ladder.id, target.ladderId)
                        assertEquals(axis, target.axis)
                        assertEquals(ladder.targetDistanceMeters, target.targetDistanceMeters)
                        assertEquals(first + 5, target.currentStageNumber)
                        assertEquals(number, target.selectedStageNumber)
                        assertEquals(RunSlotKind.MAINTENANCE, target.kind)
                        assertNull(target.challengeGoal)
                        assertNull(target.challengeStageNumber)
                        assertEquals(
                            DomainResult.Success(target),
                            ResolveRunSelection()(plan, RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(number))),
                        )
                    }
                    assertEquals(state, account.db.stageDao().getStage(account.userId.toString()))
                    assertEquals(
                        ladder,
                        account.db
                            .stageLadderDao()
                            .get(ladder.id.toString())!!
                            .toDomain(),
                    )
                    assertEquals(plan, reader().first())
                }
            }
        }

    @Test
    fun `첫 단계는 빈 낮은 목표를 내고 연속 사다리 최고 단계는 29개만 내며 이전 사다리 선택을 거절한다`() =
        runTest {
            val sample = seed()
            val ladder = storeLadder(sample, Axis.DURATION, 31, 31)
            val first = reader().first()
            assertTrue(first.lowerStageTargets.isEmpty())
            assertEquals(31..31, first.selectableStages)
            val calculator = LadderCalculator()
            val top = calculator.stepAt(ladder, ladder.maxStageNumber)!!
            account.db.stageDao().upsertStage(
                sample.stageState!!
                    .copy(
                        axis = ladder.axis,
                        ladderId = ladder.id,
                        firstStageNumber = 31,
                        firstStageGoal = ladder.firstStageGoal,
                        currentStageNumber = top.stageNumber,
                        maintenanceGoal = top.maintenanceGoal,
                        challengeGoal = null,
                        targetPace = top.paceRange,
                    ).toEntity(),
            )
            val plan = reader().first()
            assertEquals(31..60, plan.selectableStages)
            assertEquals((31..59).toSet(), plan.lowerStageTargets.keys)
            assertEquals(29, plan.lowerStageTargets.size)
            // 표본의 마지막 완료 러닝은 오래전 첫 측정뿐이라 긴 휴식 여부는 여기서 보지 않는다(LongBreakTest).
            assertTrue(plan.challenge is ChallengeAvailability.AwaitingNextGoal)
            assertTrue(plan.challengeTargets.isEmpty())
            assertEquals(StageSelection.Current, plan.defaultSelection!!.stage)
            for (number in listOf(30, 60, 61)) {
                assertEquals(
                    DomainResult.Failure(DomainError.Validation("SELECTION_STALE")),
                    ResolveRunSelection()(plan, RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(number))),
                )
            }
            assertTrue(ResolveRunSelection()(plan, RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(31))).isSuccess)
            assertEquals(
                DomainResult.Failure(DomainError.Validation("CHALLENGE_UNAVAILABLE")),
                ResolveRunSelection()(plan, RunSelection(RunSlotKind.CHALLENGE, StageSelection.Lower(31))),
            )
        }

    @Test
    fun `승급 관찰은 낮은 목표 목록도 새 현재 단계로 갱신하고 기본 선택은 Current로 유지한다`() =
        runTest {
            val sample = seed()
            reader().test {
                val before = awaitItem()
                val step = LadderCalculator().stepAt(sample.stageLadders.single(), 6)!!
                account.db.stageDao().upsertStage(
                    sample.stageState!!
                        .copy(
                            currentStageNumber = 6,
                            maintenanceGoal = step.maintenanceGoal,
                            challengeGoal = step.challengeGoal,
                            targetPace = step.paceRange,
                        ).toEntity(),
                )
                val after = awaitItem()
                assertEquals(before.version + 1, after.version)
                assertEquals((1..5).toSet(), after.lowerStageTargets.keys)
                assertTrue(after.lowerStageTargets.values.all { it.currentStageNumber == 6 })
                assertEquals(before.maintenance!!.goal, after.lowerStageTargets.getValue(5).goal)
                assertEquals(before.maintenance!!.paceRange, after.lowerStageTargets.getValue(5).paceRange)
                assertEquals(StageSelection.Current, after.defaultSelection!!.stage)
                assertEquals((7..sample.stageLadders.single().maxStageNumber).toSet(), after.challengeTargets.keys)
                assertTrue(after.challengeTargets.values.all { it.currentStageNumber == 6 })
                val selected = ResolveRunSelection()(after, RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(5))).getOrNull()!!
                assertEquals(5, selected.selectedStageNumber)
                assertEquals(6, selected.currentStageNumber)
            }
        }

    @Test
    fun `스테이지가 없으면 저장된 온보딩 완료와 유효 측정을 순서대로 요구한다`() =
        runTest {
            val sample = sample()
            reader().test {
                assertLocked(awaitItem(), StageReadiness.NEEDS_ONBOARDING)
                account.db.userProfileDao().upsert(sample.profile.toEntity(null, null))
                account.db.onboardingProgressDao().upsert(OnboardingProgress.start(account.userId, now).toEntity(null))
                account.db.stageDao().upsertMeasurements(sample.measurements.map { it.toEntity() })
                // 유효 측정이 먼저 복원돼도 명시적으로 미완료인 온보딩을 건너뛰지 않는다.
                assertLocked(reader().first(), StageReadiness.NEEDS_ONBOARDING)
                completeOnboarding()
                assertLocked(awaitItem(), StageReadiness.NEEDS_LADDER_SELECTION)
                account.db.withTransaction {
                    account.db.openHelper.writableDatabase
                        .execSQL("DELETE FROM measurement_results")
                }
                assertLocked(awaitItem(), StageReadiness.NEEDS_FIRST_ASSESSMENT)
                val invalid = sample.measurements.single().copy(valid = false, perceivedExertion = null, invalidReason = "APP_EXIT")
                account.db.stageDao().upsertMeasurements(listOf(invalid.toEntity()))
                assertLocked(reader().first(), StageReadiness.NEEDS_FIRST_ASSESSMENT)
                account.db.stageDao().upsertMeasurements(sample.measurements.map { it.toEntity() })
                assertLocked(awaitItem(), StageReadiness.NEEDS_LADDER_SELECTION)
            }
            assertNull(account.db.stageDao().getStage(account.userId.toString()))
            assertNull(account.db.weeklyRunGuideDao().get(account.userId.toString(), week))
        }

    @Test
    fun `온보딩을 완료해도 첫 유효 측정 전에는 측정 잠금이다`() =
        runTest {
            account.db.userProfileDao().upsert(sample().profile.toEntity(null, null))
            completeOnboarding()
            assertLocked(reader().first(), StageReadiness.NEEDS_FIRST_ASSESSMENT)
        }

    @Test
    fun `체중 줄이기 프로필도 온보딩 완료 뒤 첫 측정 잠금으로 간다`() =
        runTest {
            val weight =
                sample().profile.copy(
                    axis = Axis.WEIGHT,
                    goal = Goal(Axis.WEIGHT, targetWeightKg = 63.0),
                    targetDistanceMeters = null,
                    currentWeightKg = 70.0,
                )
            account.db.userProfileDao().upsert(weight.toEntity(null, null))
            completeOnboarding()
            assertLocked(reader().first(), StageReadiness.NEEDS_FIRST_ASSESSMENT)
        }

    @Test
    fun `복원한 유효 스테이지는 과거 온보딩 행 없이 열리지만 빈도는 만들지 않는다`() =
        runTest {
            val sample = seed()
            assertNull(account.db.onboardingProgressDao().get(account.userId.toString()))
            reader().test {
                assertEquals(StageReadiness.READY, awaitItem().readiness)
                account.db.userProfileDao().upsert(sample.profile.copy(weeklyFrequency = null).toEntity(null, null))
                assertLocked(awaitItem(), StageReadiness.NEEDS_ONBOARDING)
                account.db.userProfileDao().upsert(sample.profile.toEntity(null, null))
                assertEquals(StageReadiness.READY, awaitItem().readiness)
                account.db.withTransaction {
                    account.db.openHelper.writableDatabase
                        .execSQL("DELETE FROM stage_ladders")
                }
                assertLocked(awaitItem(), StageReadiness.NEEDS_LADDER_SELECTION)
            }
        }

    @Test
    fun `안내 누락은 프로필 빈도로 복구하고 캐시의 완료 수로 기록을 만들지 않는다`() =
        runTest {
            val sample = seed(withGuide = false)
            account.db.stageDao().upsertStage(sample.stageState!!.copy(weeklyCompletedRuns = 99).toEntity())
            val plan = reader().first()
            assertEquals(StageReadiness.READY, plan.readiness)
            assertEquals(0, plan.completedRuns)
            assertEquals(3, plan.weeklyFrequency)
            assertEquals(
                0,
                account.db
                    .stageDao()
                    .getStage(account.userId.toString())!!
                    .weeklyCompletedRuns,
            )
            assertTrue(
                account.db
                    .weeklyRunGuideDao()
                    .get(account.userId.toString(), week)!!
                    .recognizedRunIds
                    .isEmpty(),
            )
        }

    @Test
    fun `프로필 필수 값이 없으면 안내 누락을 임의 값으로 복구하지 않는다`() =
        runTest {
            val sample = seed(withGuide = false)
            for (profile in listOf(
                sample.profile.copy(weeklyFrequency = null),
                sample.profile.copy(axis = null, goal = null),
                sample.profile.copy(experience = null),
            )) {
                account.db.userProfileDao().upsert(profile.toEntity(null, null))
                assertLocked(reader().first(), StageReadiness.NEEDS_ONBOARDING)
                assertNull(account.db.weeklyRunGuideDao().get(account.userId.toString(), week))
                assertNull(account.db.stageRuleCursorDao().get(account.userId.toString()))
            }
        }

    @Test
    fun `월요일에는 새 안내를 저장하고 이번 주 빈도는 이후 프로필 변경에도 고정한다`() =
        runTest {
            val sample = seed()
            reader().test {
                val original = awaitItem()
                account.db.userProfileDao().upsert(sample.profile.copy(weeklyFrequency = 4).toEntity(null, null))
                assertEquals(original, reader().first())
                // 주를 넘기기 전에 다음 주 빈도(5)를 저장해 둔다. Room 변경 알림은 백그라운드에서 늦게 올 수 있어서,
                // 빈도 4의 알림이 주를 넘긴 뒤 도착하면 새 주가 4로 시작했다. 미리 5를 저장하면 언제 재평가해도 새 주는 5다.
                account.db.userProfileDao().upsert(sample.profile.copy(weeklyFrequency = 5).toEntity(null, null))
                assertEquals(original, reader().first())
                clock.advance(Duration.ofDays(7))
                // 같은 값을 다시 저장해 재평가를 일으킨다. 프로필 invalidation으로 재평가해도 새 주 첫 빈도를 고정한다.
                account.db.userProfileDao().upsert(sample.profile.copy(weeklyFrequency = 5).toEntity(null, null))
                var monday = awaitItem()
                while (monday.weekStart != week.plusWeeks(1)) {
                    monday = awaitItem()
                }
                assertEquals(week.plusWeeks(1), monday.weekStart)
                assertEquals(5, monday.weeklyFrequency)
                assertEquals(0, monday.completedRuns)
                assertEquals(original.currentStageNumber, monday.currentStageNumber)
                assertEquals(original.version + 1, monday.version)
                assertEquals(
                    3,
                    account.db
                        .weeklyRunGuideDao()
                        .get(account.userId.toString(), week)!!
                        .guide.weeklyFrequency,
                )
                assertEquals(
                    week.plusWeeks(1),
                    account.db
                        .stageDao()
                        .getStage(account.userId.toString())!!
                        .belongingWeek,
                )
                assertEquals(
                    week.plusWeeks(1),
                    account.db
                        .stageRuleCursorDao()
                        .get(account.userId.toString())!!
                        .lastEvaluatedWeek,
                )
            }
        }

    @Test
    fun `열린 화면은 DB 변경 없이 월요일 자정 tick으로 완료 수를 갱신한다`() =
        runTest {
            seed()
            account.db.weeklyRunGuideDao().addRecognizedRuns(
                account.userId.toString(),
                week,
                setOf(RunFixtures.runId(1).toString(), RunFixtures.runId(2).toString()),
            )
            clock.advance(Duration.ofDays(6).plusHours(14).plusMinutes(59))
            reader().test {
                val sunday = awaitItem()
                assertEquals(2, sunday.completedRuns)
                val outbox = account.outbox()
                val previousGuide = account.db.weeklyRunGuideDao().get(account.userId.toString(), week)
                clock.advance(Duration.ofMinutes(1))
                midnight.send(Unit)
                val monday = awaitItem()
                assertEquals(week.plusWeeks(1), monday.weekStart)
                assertEquals(0, monday.completedRuns)
                assertEquals(3, monday.weeklyFrequency)
                assertEquals(1, monday.nextSlotIndex)
                assertEquals(RunSlotKind.MAINTENANCE, monday.defaultKind)
                assertEquals(sunday.currentStageNumber, monday.currentStageNumber)
                assertEquals(sunday.maintenance, monday.maintenance)
                assertEquals(sunday.version + 1, monday.version)
                assertEquals(previousGuide, account.db.weeklyRunGuideDao().get(account.userId.toString(), week))
                assertEquals(outbox.size + 1, account.outbox().size)
                assertEquals(monday, reader().first())
                expectNoEvents()
            }
        }

    @Test
    fun `시각 변경 broadcast만으로 열린 화면의 소속 주를 다시 평가한다`() =
        runTest {
            seed()
            reader().test {
                val initial = awaitItem()
                clock.advance(Duration.ofDays(7))
                broadcast(Intent.ACTION_TIME_CHANGED)
                val monday = awaitItem()
                assertEquals(week.plusWeeks(1), monday.weekStart)
                assertEquals(initial.currentStageNumber, monday.currentStageNumber)
                assertEquals(initial.version + 1, monday.version)
            }
        }

    @Test
    fun `시간대 변경은 열린 화면의 주만 갱신하고 이전 안내의 기록은 보존한다`() =
        runTest {
            seed()
            account.db.weeklyRunGuideDao().addRecognizedRuns(
                account.userId.toString(),
                week,
                setOf(RunFixtures.runId(1).toString()),
            )
            clock.advance(Duration.ofDays(6).plusHours(14).plusMinutes(30))
            reader().test {
                val sunday = awaitItem()
                val previousGuide = account.db.weeklyRunGuideDao().get(account.userId.toString(), week)
                clock.moveTo(ZoneId.of("Pacific/Kiritimati"))
                broadcast(Intent.ACTION_TIMEZONE_CHANGED)
                val monday = awaitItem()
                assertEquals(week.plusWeeks(1), monday.weekStart)
                assertEquals(0, monday.completedRuns)
                assertEquals(sunday.currentStageNumber, monday.currentStageNumber)
                assertEquals(sunday.version + 1, monday.version)
                assertEquals(previousGuide, account.db.weeklyRunGuideDao().get(account.userId.toString(), week))
                assertEquals(
                    clock.zoneId(),
                    account.db
                        .stageRuleCursorDao()
                        .get(account.userId.toString())!!
                        .zoneId,
                )
            }
        }

    @Test
    fun `같은 주 자정과 시각 변경도 재평가하지만 내용이 같으면 방출 버전 저장값을 유지한다`() =
        runTest {
            seed()
            reader().test {
                val initial = awaitItem()
                val state = account.db.stageDao().getStage(account.userId.toString())
                val cursor = account.db.stageRuleCursorDao().get(account.userId.toString())
                val guide = account.db.weeklyRunGuideDao().get(account.userId.toString(), week)
                val outbox = account.outbox()
                clock.advance(Duration.ofHours(15))
                midnight.send(Unit)
                awaitEvaluation(clock.now())
                assertEquals(initial, reader().first())
                expectNoEvents()
                clock.advance(Duration.ofHours(1))
                broadcast(Intent.ACTION_TIME_CHANGED)
                awaitEvaluation(clock.now())
                assertEquals(initial, reader().first())
                expectNoEvents()
                assertEquals(state, account.db.stageDao().getStage(account.userId.toString()))
                assertEquals(cursor, account.db.stageRuleCursorDao().get(account.userId.toString()))
                assertEquals(guide, account.db.weeklyRunGuideDao().get(account.userId.toString(), week))
                assertEquals(outbox, account.outbox())
            }
        }

    @Test
    fun `변경 없는 재구독과 무관한 invalidation은 버전과 평가 저장값을 바꾸지 않는다`() =
        runTest {
            val sample = seed()
            reader().test {
                val first = awaitItem()
                val cursor = account.db.stageRuleCursorDao().get(account.userId.toString())
                val outbox = account.outbox()
                for (table in listOf("stage_states", "stage_rule_cursor", "weekly_run_guides")) {
                    account.failOn(table)
                    account.failOn(table, "UPDATE")
                }
                repeat(4) {
                    clock.advance(Duration.ofMinutes(1))
                    account.db.userProfileDao().upsert(sample.profile.copy(currentWeightKg = 60.0 + it).toEntity(null, null))
                    assertEquals(first, reader().first())
                }
                // 처음 달려요도 같은 계획이다. 경험 차이로 달리기 종류나 안내가 바뀌지 않는다(2026-11-05 인터벌 제거).
                account.db.userProfileDao().upsert(sample.profile.copy(experience = Experience.NEW).toEntity(null, null))
                assertEquals(first, reader().first())
                assertEquals(cursor, account.db.stageRuleCursorDao().get(account.userId.toString()))
                assertEquals(outbox, account.outbox())
                expectNoEvents()
            }
        }

    @Test
    fun `한 트랜잭션으로 도착한 현재 단계와 완료 목록을 새 목표와 함께 관찰한다`() =
        runTest {
            val sample = seed()
            val ladder = sample.stageLadders.single()
            val next = LadderCalculator().stepAt(ladder, 6)!!
            reader().test {
                val initial = awaitItem()
                account.db.withTransaction {
                    account.db.stageDao().upsertStage(
                        checkNotNull(sample.stageState)
                            .copy(
                                currentStageNumber = 6,
                                maintenanceGoal = next.maintenanceGoal,
                                challengeGoal = next.challengeGoal,
                                targetPace = next.paceRange,
                            ).toEntity(),
                    )
                    account.db.weeklyRunGuideDao().addRecognizedRuns(
                        account.userId.toString(),
                        week,
                        setOf(RunFixtures.runId(1).toString(), RunFixtures.runId(2).toString()),
                    )
                }
                val changed = awaitItem()
                assertEquals(initial.version + 1, changed.version)
                assertEquals(6, changed.currentStageNumber)
                assertEquals(2, changed.completedRuns)
                assertEquals(RunSlotKind.CHALLENGE, changed.defaultKind)
                assertEquals(next.maintenanceGoal, changed.maintenance!!.goal)
                val challenge = changed.challenge as ChallengeAvailability.Available
                assertEquals(7, challenge.targetStage)
                assertEquals(next.challengeGoal, challenge.goal)
            }
        }

    @Test
    fun `조회와 주 전환은 유효한 재측정 예약을 미리 보여 주며 적용하거나 취소하지 않는다`() =
        runTest {
            val sample = seed()
            val reservation =
                sample.ladderReservations.single().copy(
                    id = RunFixtures.runId(90),
                    boundary = ReservationBoundary.NEXT_STAGE_RUN,
                    status = LadderReservationStatus.RESERVED,
                    appliedLadderId = null,
                    startStageNumber = null,
                    appliedAt = null,
                    appliedWeek = null,
                )
            account.db.stageDao().upsertReservations(listOf(reservation.toEntity()))
            val initial = reader().first()
            assertEquals(reservation.selectedFirstGoal, initial.pendingReplacement!!.firstGoal)
            clock.advance(Duration.ofDays(7))
            val monday = reader().first()
            assertEquals(initial.ladderId, monday.ladderId)
            assertEquals(initial.currentStageNumber, monday.currentStageNumber)
            assertEquals(reservation.toEntity(), account.db.stageDao().getReservation(reservation.id.toString()))
            assertEquals(
                1,
                account.db
                    .stageLadderDao()
                    .list(account.userId.toString())
                    .size,
            )
        }

    @Test
    fun `첫 평가 outbox 오류는 잠금 상태를 방출하지 않으며 다시 관찰하면 복구한다`() =
        runTest {
            seed()
            val before = account.db.stageDao().getStage(account.userId.toString())
            clock.advance(Duration.ofDays(7))
            account.failOn("outbox")
            reader().test {
                // Room·outbox 예외는 화면 경계에서 처리할 수 있게 그대로 전달한다.
                assertTrue(awaitError() is android.database.sqlite.SQLiteException)
            }
            assertEquals(before, account.db.stageDao().getStage(account.userId.toString()))
            assertNull(account.db.weeklyRunGuideDao().get(account.userId.toString(), week.plusWeeks(1)))
            assertNull(account.db.stageRuleCursorDao().get(account.userId.toString()))
            assertTrue(account.outbox().isEmpty())
            account.clearFailures("outbox")
            val recovered = reader().first()
            assertEquals(StageReadiness.READY, recovered.readiness)
            assertEquals(week.plusWeeks(1), recovered.weekStart)
            assertEquals(5, recovered.currentStageNumber)
            assertEquals(1, account.outbox().size)
        }

    @Test
    fun `현재 계정의 엔진 계약 오류는 온보딩 상태로 바꾸거나 숨기지 않는다`() =
        runTest {
            seed()
            val rules = StageRuleEngineImpl()
            val invalidEngine =
                object : StageRuleEngine by rules {
                    override fun prepare(
                        state: StageState?,
                        reservations: List<LadderReservation>,
                        clock: Clock,
                        weekly: WeeklyPreparationContext,
                    ): StartDecision = rules.prepare(state, reservations, clock, weekly).copy(stageState = null)
                }
            readerWith(invalidEngine)().test {
                assertTrue(awaitError() is IllegalStateException)
            }
            assertTrue(account.outbox().isEmpty())
            assertEquals(StageReadiness.READY, reader().first().readiness)
        }

    @Test
    fun `실제 수집을 취소하면 잠금 상태 없이 관찰을 끝내고 Room 평가를 롤백한다`() =
        runTest {
            seed()
            val before = account.db.stageDao().getStage(account.userId.toString())
            val previousGuide = account.db.weeklyRunGuideDao().get(account.userId.toString(), week)
            clock.advance(Duration.ofDays(7))
            val writingOutbox = CompletableDeferred<Unit>()
            val resumeWrite = CountDownLatch(1)
            val ids = SeededIdGenerator(29)
            val gatedIds =
                object : IdGenerator {
                    override fun newId(): Id {
                        // guide·cursor·StageState를 쓴 트랜잭션 안에서 outbox 저장 직전에 멈춘다.
                        writingOutbox.complete(Unit)
                        check(resumeWrite.await(10, TimeUnit.SECONDS)) { "Cancellation did not release the outbox write" }
                        return ids.newId()
                    }
                }
            val source =
                ObserveTodayRunPlan(
                    account.databases,
                    clock,
                    StageRuleEngineImpl(),
                    OutboxWriter(gatedIds),
                    ClockTicker(context, clock) { midnight.receive() },
                )
            val observed = mutableListOf<TodayRunPlan>()
            var stopped = false
            val collection =
                launch {
                    try {
                        source().collect { observed.add(it) }
                    } finally {
                        stopped = true
                    }
                }
            try {
                writingOutbox.await()
                collection.cancel()
            } finally {
                resumeWrite.countDown()
                collection.cancelAndJoin()
            }
            assertTrue(collection.isCancelled)
            assertTrue(stopped)
            assertTrue(observed.isEmpty())
            assertEquals(before, account.db.stageDao().getStage(account.userId.toString()))
            assertEquals(previousGuide, account.db.weeklyRunGuideDao().get(account.userId.toString(), week))
            assertNull(account.db.weeklyRunGuideDao().get(account.userId.toString(), week.plusWeeks(1)))
            assertNull(account.db.stageRuleCursorDao().get(account.userId.toString()))
            assertTrue(account.outbox().isEmpty())
            val recovered = reader().first()
            assertEquals(StageReadiness.READY, recovered.readiness)
            assertEquals(week.plusWeeks(1), recovered.weekStart)
            assertEquals(1, account.outbox().size)
        }

    @Test
    fun `평가 저장 실패는 새 주 안내 스테이지와 outbox를 함께 되돌린다`() =
        runTest {
            seed()
            reader().first()
            val before = account.db.stageDao().getStage(account.userId.toString())
            val outbox = account.outbox()
            clock.advance(Duration.ofDays(7))
            account.failOn("stage_rule_cursor", "UPDATE")
            assertTrue(runCatching { reader().first() }.isFailure)
            assertEquals(before, account.db.stageDao().getStage(account.userId.toString()))
            assertNull(account.db.weeklyRunGuideDao().get(account.userId.toString(), week.plusWeeks(1)))
            assertEquals(outbox, account.outbox())
            account.clearFailures("stage_rule_cursor", "UPDATE")
            assertEquals(week.plusWeeks(1), reader().first().weekStart)
            assertEquals(outbox.size + 1, account.outbox().size)
        }

    @Test
    fun `여정 마지막 단계를 깨면 다음 목표 대기이고 도전 차례도 기록 유지로 안내한다`() =
        runTest {
            val sample = seed()
            val top = seedLastStage(sample)
            account.db.withTransaction {
                account.db.weeklyRunGuideDao().addRecognizedRuns(
                    account.userId.toString(),
                    week,
                    setOf(RunFixtures.runId(1).toString(), RunFixtures.runId(2).toString()),
                )
            }
            seedCompletedRun(RunFixtures.runId(41), endedAt = now.minus(Duration.ofDays(1)))
            val plan = reader().first()
            assertEquals(ChallengeAvailability.AwaitingNextGoal(longBreak = false), plan.challenge)
            assertTrue(plan.challengeTargets.isEmpty())
            // US6-5·FR-044: 주간 배치의 도전 차례여도 기록 유지로 시작하고 저장한 배치는 바꾸지 않는다.
            assertEquals(3, plan.nextSlotIndex)
            assertEquals(RunSlotKind.MAINTENANCE, plan.defaultKind)
            assertEquals(RunSelection(RunSlotKind.MAINTENANCE), plan.defaultSelection)
            assertEquals(top.maintenanceGoal, plan.maintenance!!.goal)
            assertEquals(
                RunSlotKind.CHALLENGE,
                account.db
                    .weeklyRunGuideDao()
                    .get(account.userId.toString(), week)!!
                    .guide.slotKinds
                    .last(),
            )
            // 기록 유지와 낮은 스테이지는 그대로 고를 수 있고 도전만 막는다.
            assertTrue(ResolveRunSelection()(plan, RunSelection(RunSlotKind.MAINTENANCE)).isSuccess)
            assertTrue(
                ResolveRunSelection()(plan, RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(top.stageNumber - 1))).isSuccess,
            )
            assertEquals(
                DomainResult.Failure(DomainError.Validation("CHALLENGE_UNAVAILABLE")),
                ResolveRunSelection()(plan, RunSelection(RunSlotKind.CHALLENGE)),
            )
        }

    @Test
    fun `다음 목표 대기 중 마지막 러닝이 14일을 넘었으면 긴 휴식으로 안내한다`() =
        runTest {
            val sample = seed()
            seedLastStage(sample)
            val lastRunEnd = now.minus(Duration.ofDays(1))
            seedCompletedRun(RunFixtures.runId(41), endedAt = lastRunEnd)
            assertEquals(ChallengeAvailability.AwaitingNextGoal(longBreak = false), reader().first().challenge)

            clock.advance(Duration.between(now, lastRunEnd.plus(Duration.ofDays(20))))
            val plan = reader().first()

            assertEquals(ChallengeAvailability.AwaitingNextGoal(longBreak = true), plan.challenge)
            assertEquals(RunSlotKind.MAINTENANCE, plan.defaultKind)
        }

    @Test
    fun `도전할 단계가 남은 여정 중간의 긴 휴식은 도전 자격을 바꾸지 않는다`() =
        runTest {
            seed()
            clock.advance(Duration.ofDays(30))

            assertTrue(reader().first().challenge is ChallengeAvailability.Available)
        }

    @Test
    fun `READY면 저장된 여정의 번호 종류 고정값 여정 목표 단계 수를 채운다`() =
        runTest {
            val sample = seed(bundle = sample(SampleScenario.STAGE_FIRST_JOURNEY_EXTEND))
            val ladder = sample.stageLadders.single()
            val journey = sample.journeys.single()

            val plan = reader().first()

            assertEquals(StageReadiness.READY, plan.readiness)
            assertEquals(
                JourneySummary(
                    journeyId = journey.id,
                    journeyIndex = 1,
                    kind = journey.kind,
                    fixedGoal = journey.fixedGoal,
                    journeyGoal = ladder.journeyGoal!!,
                    intermediateGoal = ladder.intermediateGoal!!,
                    stageCount = journey.stageCount,
                ),
                plan.journey,
            )
            assertEquals(ladder.maxStageNumber, plan.journey!!.stageCount)
        }

    @Test
    fun `stage-1 사다리에는 여정 요약이 없다`() =
        runTest {
            val sample = seed()
            storeLadder(sample, Axis.RECORD, first = 1, current = 3)

            val legacy = reader().first()

            assertEquals(StageReadiness.READY, legacy.readiness)
            assertNull(legacy.journey)
        }

    @Test
    fun `2번째 여정에서는 그 여정의 1단계부터 현재까지만 고르고 1번째 여정 단계는 고를 수 없다`() =
        runTest {
            val sample = seed(bundle = sample(SampleScenario.STAGE_FIRST_JOURNEY_EXTEND))
            val first = sample.stageLadders.single()
            val firstJourney = sample.journeys.single()
            val calculator = LadderCalculator()
            // 1번째 여정 6단계를 깬 값으로 같은 고정값의 다음 여정을 시작한다. 단계 번호는 다시 1부터다.
            val plan =
                calculator.create(
                    JourneyLadderInput(
                        kind = first.kind!!,
                        axis = first.axis,
                        fixedDurationMs = first.fixedDurationMs,
                        targetDistanceMeters = first.targetDistanceMeters,
                        firstStageGoal = calculator.stepAt(first, 6)!!.maintenanceGoal,
                        journeyGoal = first.journeyGoal,
                        firstPaceRange = calculator.stepAt(first, 6)!!.paceRange,
                    ),
                )
            val second =
                calculator
                    .createJourney(
                        plan = plan,
                        source = LadderSource.NEXT_JOURNEY,
                        previous = first,
                        finalTarget = first.journeyGoal,
                        intermediateGoal = false,
                        basis =
                            LadderBasis(
                                account.userId,
                                basisRunId = RunFixtures.runId(51),
                                profileChangeId = Id(UUID(7, 1)),
                            ),
                        clock = clock,
                        appliedProfileGoal = first.appliedProfileGoal,
                    )
            val nextJourney =
                firstJourney.copy(
                    id = second.journeyId!!,
                    ladderId = second.id,
                    stageCount = second.maxStageNumber,
                    startBasis = JourneyStartBasis.PREVIOUS_JOURNEY,
                    startBasisId = firstJourney.id,
                    startedAt = now,
                )
            val current = 3
            val step = calculator.stepAt(second, current)!!
            account.db.withTransaction {
                account.db.stageLadderDao().insert(second.toEntity())
                account.db.journeyDao().upsertJourneys(
                    listOf(
                        firstJourney.copy(endedAt = now, endReason = JourneyEndReason.NEXT_JOURNEY).toEntity(),
                        nextJourney.toEntity(),
                    ),
                )
                account.db.stageDao().upsertStage(
                    sample.stageState!!
                        .copy(
                            ladderId = second.id,
                            journeyId = second.journeyId,
                            journeyKind = second.kind,
                            firstStageNumber = 1,
                            firstStageGoal = second.firstStageGoal,
                            currentStageNumber = current,
                            reachedAt = now,
                            maintenanceGoal = step.maintenanceGoal,
                            challengeGoal = step.challengeGoal,
                            targetPace = step.paceRange,
                        ).toEntity(),
                )
            }

            val today = reader().first()

            assertEquals(second.journeyId, today.journey!!.journeyId)
            assertEquals(2, today.journey!!.journeyIndex)
            assertEquals(second.maxStageNumber, today.journey!!.stageCount)
            assertEquals(second.id, today.ladderId)
            assertEquals(1..current, today.selectableStages)
            // 낮은 단계 목표는 2번째 여정 사다리에서만 읽는다. 같은 번호의 1번째 여정 목표가 아니다.
            assertEquals(
                (1 until current).associateWith { calculator.stepAt(second, it)!!.maintenanceGoal },
                today.lowerStageTargets.mapValues { it.value.goal },
            )
            for (n in 1 until current) {
                assertNotEquals(calculator.stepAt(first, n)!!.maintenanceGoal, today.lowerStageTargets.getValue(n).goal)
            }
            assertEquals(
                calculator.stepAt(second, 1)!!.maintenanceGoal,
                ResolveRunSelection()(today, RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(1))).getOrNull()!!.goal,
            )
            assertEquals(
                (current + 1..second.maxStageNumber).toSet(),
                today.challengeTargets.keys,
            )
            assertTrue(
                ResolveRunSelection()(today, RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(current + 1))) is
                    DomainResult.Failure,
            )
        }

    private suspend fun seedLastStage(sample: SampleBundle): com.learnrun.core.domain.stage.model.LadderStep {
        val ladder = sample.stageLadders.single()
        val top = LadderCalculator().stepAt(ladder, ladder.maxStageNumber)!!
        account.db.stageDao().upsertStage(
            sample.stageState!!
                .copy(
                    currentStageNumber = top.stageNumber,
                    maintenanceGoal = top.maintenanceGoal,
                    challengeGoal = null,
                    targetPace = top.paceRange,
                ).toEntity(),
        )
        return top
    }

    private suspend fun seedCompletedRun(
        id: Id,
        endedAt: Instant,
        kind: RunKind = RunKind.MAINTENANCE,
        completed: Boolean? = true,
    ) {
        val base = RunFixtures.fullRun(id)
        val run =
            base.copy(
                userId = account.userId,
                kind = kind,
                startedAt = endedAt.minus(Duration.ofMinutes(30)),
                tracking = base.tracking.copy(endedAt = endedAt, completed = completed),
                judgement = Judgement(JudgementStatus.NOT_APPLICABLE, endedAt, false, completed == true),
            )
        account.db.runDao().upsertRun(run.toAggregate().run)
    }

    @Test
    fun `종료된 기록 줄이기 도전만 판정 중 목록에 넣고 상태를 확정하지 않는다`() =
        runTest {
            seed()
            reader().test {
                val initial = awaitItem()
                account.db.withTransaction {
                    for (index in 1..10) {
                        val axis =
                            when (index) {
                                2 -> Axis.DURATION
                                6 -> Axis.DISTANCE
                                else -> Axis.RECORD
                            }
                        val kind =
                            when (index) {
                                1 -> RunKind.MAINTENANCE
                                7 -> RunKind.ASSESSMENT
                                8 -> RunKind.MAINTENANCE
                                else -> RunKind.CHALLENGE
                            }
                        val status =
                            when (index) {
                                5 -> JudgementStatus.FAILED
                                9 -> JudgementStatus.PASSED
                                10 -> JudgementStatus.NOT_APPLICABLE
                                else -> JudgementStatus.PENDING
                            }
                        val base = RunFixtures.fullRun(RunFixtures.runId(index))
                        val run =
                            base.copy(
                                userId = account.userId,
                                kind = kind,
                                start = base.start.copy(axis = axis),
                                tracking = base.tracking.copy(endedAt = if (index == 3) null else base.endedAt),
                                report = null,
                                judgement =
                                    if (status == JudgementStatus.PENDING) Judgement.initial() else Judgement(status, now, false, false),
                            )
                        account.db.runDao().upsertRun(run.toAggregate().run)
                    }
                }
                val pending = awaitItem()
                assertEquals(listOf(RunFixtures.runId(4)), pending.judgementPendingRunIds)
                assertEquals(initial.copy(version = initial.version + 1, judgementPendingRunIds = pending.judgementPendingRunIds), pending)
                for (kind in listOf(RunSlotKind.MAINTENANCE, RunSlotKind.CHALLENGE)) {
                    assertTrue(ResolveRunSelection()(pending, RunSelection(kind)).isSuccess)
                }
                val run = account.db.runDao().getRun(RunFixtures.runId(4).toString())!!
                assertEquals(JudgementStatus.PENDING, run.judgement.status)
                val arrived =
                    run.copy(
                        report =
                            RunFixtures
                                .fullRun(RunFixtures.runId(4))
                                .toAggregate()
                                .run.report,
                    )
                account.db.runDao().upsertRun(arrived)
                // report 저장만으로 판정을 대신 확정하지 않는다. T042·T043의 확정 저장 뒤 목록에서 빠진다.
                assertEquals(pending, reader().first())
                expectNoEvents()
                account.db.runDao().upsertRun(
                    arrived.copy(judgement = run.judgement.copy(status = JudgementStatus.FAILED, finalizedAt = now)),
                )
                val finalized = awaitItem()
                assertTrue(finalized.judgementPendingRunIds.isEmpty())
                assertEquals(initial.copy(version = pending.version + 1), finalized)
            }
        }

    @Test
    fun `판정 중은 줄이기 여정 도전에만 붙고 늘리기와 버티기 도전에는 붙지 않는다`() =
        runTest {
            seed()
            val cases =
                listOf(
                    Triple(21, Axis.DISTANCE, JourneyKind.REDUCE),
                    Triple(22, Axis.DURATION, JourneyKind.EXTEND),
                    Triple(23, Axis.DURATION, JourneyKind.HOLD),
                    Triple(24, Axis.DISTANCE, JourneyKind.HOLD),
                )
            account.db.withTransaction {
                for ((index, axis, journeyKind) in cases) {
                    val base = RunFixtures.fullRun(RunFixtures.runId(index))
                    val run =
                        base.copy(
                            userId = account.userId,
                            kind = RunKind.CHALLENGE,
                            start =
                                base.start.copy(
                                    axis = axis,
                                    journeyId = Id(UUID(5, index.toLong())),
                                    journeyKind = journeyKind,
                                    stageRuleVersion = "stage-2.0.0",
                                ),
                            report = null,
                            judgement = Judgement.initial(),
                        )
                    account.db.runDao().upsertRun(run.toAggregate().run)
                }
            }

            // Edge Cases·FR-037: 늘리기의 고정 시간 안 거리는 종료 때 바로 계산되므로 report 전 잠깐의 PENDING도 "판정 중"이 아니다.
            assertEquals(listOf(RunFixtures.runId(21)), reader().first().judgementPendingRunIds)
        }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `닫힌 이전 DB의 관찰 오류가 current 교체 전 도착해도 새 계정을 관찰한다`() =
        runTest {
            seed()
            val previousDb = account.db
            val failObservation = CompletableDeferred<Unit>()
            val stoppedTicker = CompletableDeferred<Unit>()
            val source =
                ObserveTodayRunPlan(
                    account.databases,
                    clock,
                    StageRuleEngineImpl(),
                    OutboxWriter(SeededIdGenerator(29)),
                    ClockTicker(context, clock) {
                        if (account.databases.current.value
                                ?.database === previousDb
                        ) {
                            try {
                                failObservation.await()
                                // 관찰 오류가 계정 게시보다 먼저 도착하도록 순서를 고정한다.
                                throw IllegalStateException("Closed account database observation")
                            } finally {
                                stoppedTicker.complete(Unit)
                            }
                        } else {
                            awaitCancellation()
                        }
                    },
                )
            source().test {
                val first = awaitItem()
                assertEquals(StageReadiness.READY, first.readiness)
                // UserDatabaseProvider.open은 close 뒤 새 계정을 게시한다. 그 사이 상태를 고정한다.
                previousDb.close()
                assertTrue(
                    account.databases.current.value
                        ?.database === previousDb,
                )
                // isOpen은 단언하지 않는다. in-memory Room은 close 직후 남은 관찰 쿼리가 DB를 다시 열 수 있어 결과가 흔들린다.
                failObservation.complete(Unit)
                stoppedTicker.await()
                runCurrent()
                expectNoEvents()
                val other = Id(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000001"))
                account.databases.open(other)
                assertLocked(awaitItem(), StageReadiness.NEEDS_ONBOARDING)
                seed()
                val next = awaitItem()
                assertEquals(StageReadiness.READY, next.readiness)
                assertNotEquals(first.ladderId, next.ladderId)
                assertTrue(next.judgementPendingRunIds.isEmpty())
                account.databases.lock()
                assertLocked(awaitItem(), StageReadiness.NEEDS_ONBOARDING)
            }
        }

    @Test
    fun `닫힌 이전 DB의 SQLException도 current 교체 전 도착하면 버리고 새 계정을 관찰한다`() =
        assertClosedDatabaseSqlErrorWaitsForNextAccount(reopenAfterClose = false)

    @Test
    fun `닫힌 이전 DB가 남은 쿼리로 다시 열려도 그 SQLException은 버린다`() = assertClosedDatabaseSqlErrorWaitsForNextAccount(reopenAfterClose = true)

    /** 계정 전환 중 닫힌 이전 DB의 관찰이 SQLException으로 끝나는 상황(S15P31E104-351)을 고정한다. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun assertClosedDatabaseSqlErrorWaitsForNextAccount(reopenAfterClose: Boolean) =
        runTest {
            seed()
            val previousDb = account.db
            val failObservation = CompletableDeferred<Unit>()
            val stoppedTicker = CompletableDeferred<Unit>()
            val prepared = AtomicInteger()
            val secondEvaluation = CompletableDeferred<Unit>()
            val rules = StageRuleEngineImpl()
            val engine =
                object : StageRuleEngine by rules {
                    override fun prepare(
                        state: StageState?,
                        reservations: List<LadderReservation>,
                        clock: Clock,
                        weekly: WeeklyPreparationContext,
                    ): StartDecision {
                        if (prepared.incrementAndGet() == 2) secondEvaluation.complete(Unit)
                        return rules.prepare(state, reservations, clock, weekly)
                    }
                }
            val source =
                ObserveTodayRunPlan(
                    account.databases,
                    clock,
                    engine,
                    OutboxWriter(SeededIdGenerator(29)),
                    ClockTicker(context, clock) {
                        if (account.databases.current.value
                                ?.database === previousDb
                        ) {
                            try {
                                failObservation.await()
                                // UserDatabaseProvider.open이 새 계정을 게시하기 전에 이전 DB를 닫은 구간이다.
                                previousDb.close()
                                if (reopenAfterClose) {
                                    // in-memory Room은 close 뒤 남은 쿼리가 DB를 다시 열 수 있다. isOpen이 true인 상태를 고정한다.
                                    previousDb.openHelper.writableDatabase
                                }
                                throw SQLiteException("no such table: stage_states")
                            } finally {
                                stoppedTicker.complete(Unit)
                            }
                        } else {
                            awaitCancellation()
                        }
                    },
                )
            source().test {
                val first = awaitItem()
                assertEquals(StageReadiness.READY, first.readiness)
                // 첫 구독은 평가가 두 번 돈다(같은 값이라 distinctUntilChanged가 두 번째를 거른다).
                // 두 번째 평가 트랜잭션이 끝나야 close가 진행 중 트랜잭션을 끊지 않아, 경계에 닿는 오류가 이 SQLException 하나다.
                // Room 쓰기 트랜잭션은 한 번에 하나라 빈 트랜잭션이 끝나면 앞선 평가 트랜잭션도 끝난 것이다.
                secondEvaluation.await()
                previousDb.withTransaction {}
                runCurrent()
                failObservation.complete(Unit)
                stoppedTicker.await()
                runCurrent()
                expectNoEvents()
                assertTrue(previousDb.isClosedOrClosing)
                assertEquals(reopenAfterClose, previousDb.isOpen)
                assertSame(previousDb, account.databases.currentOrNull())
                val other = Id(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000002"))
                account.databases.open(other)
                assertLocked(awaitItem(), StageReadiness.NEEDS_ONBOARDING)
                seed()
                val next = awaitItem()
                assertEquals(StageReadiness.READY, next.readiness)
                assertNotEquals(first.ladderId, next.ladderId)
                account.databases.lock()
                assertLocked(awaitItem(), StageReadiness.NEEDS_ONBOARDING)
            }
        }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `새 DB 생성이 실패해 닫힌 current가 남으면 원래 오류를 제한 시간 뒤 전파한다`() =
        runTest {
            seed()
            reader().first()
            val previousDb = account.db
            val provider =
                UserDatabaseProvider(context) { _, name ->
                    if (name == UserDatabaseProvider.fileName(account.userId)) previousDb else error("replacement factory failed")
                }
            provider.open(account.userId)
            val fail = CompletableDeferred<Unit>()
            val original = IllegalStateException("closed database")
            val source =
                ObserveTodayRunPlan(
                    provider,
                    clock,
                    StageRuleEngineImpl(),
                    OutboxWriter(SeededIdGenerator(29)),
                    ClockTicker(context, clock) {
                        fail.await()
                        throw original
                    },
                )
            try {
                source().test {
                    assertEquals(StageReadiness.READY, awaitItem().readiness)
                    try {
                        provider.open(RunFixtures.runId(903))
                        error("factory must fail")
                    } catch (expected: IllegalStateException) {
                        assertEquals("replacement factory failed", expected.message)
                    }
                    assertSame(previousDb, provider.currentOrNull())
                    assertTrue(!previousDb.isOpen)
                    fail.complete(Unit)
                    runCurrent()
                    expectNoEvents()
                    advanceTimeBy(ObserveTodayRunPlan.CLOSED_DATABASE_WAIT_MS - 1)
                    runCurrent()
                    expectNoEvents()
                    advanceTimeBy(1)
                    runCurrent()
                    // 코루틴 스택 복구는 예외를 복사할 수 있으므로 timeout으로 바뀌지 않았는지 검사한다.
                    val failure = awaitError()
                    assertEquals(original.javaClass, failure.javaClass)
                    assertEquals(original.message, failure.message)
                }
            } finally {
                provider.lock()
            }
        }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `닫힌 DB 교체 대기 중 수집 취소는 timeout 오류를 만들지 않는다`() =
        runTest {
            seed()
            reader().first()
            val db = account.db
            val fail = CompletableDeferred<Unit>()
            val tickerStopped = CompletableDeferred<Unit>()
            val source =
                ObserveTodayRunPlan(
                    account.databases,
                    clock,
                    StageRuleEngineImpl(),
                    OutboxWriter(SeededIdGenerator(29)),
                    ClockTicker(context, clock) {
                        try {
                            fail.await()
                            error("closed database")
                        } finally {
                            tickerStopped.complete(Unit)
                        }
                    },
                )
            source().test {
                assertEquals(StageReadiness.READY, awaitItem().readiness)
                db.close()
                fail.complete(Unit)
                tickerStopped.await()
                runCurrent()
                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
                advanceTimeBy(ObserveTodayRunPlan.CLOSED_DATABASE_WAIT_MS * 2)
                runCurrent()
            }
        }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `provider open의 실제 close와 계정 게시 사이 오류는 새 DB 게시까지 기다린다`() =
        runTest {
            seed()
            reader().first()
            val oldDb = account.db
            val creating = CountDownLatch(1)
            val publish = CountDownLatch(1)
            val provider =
                UserDatabaseProvider(context) { ctx, name ->
                    if (name == UserDatabaseProvider.fileName(account.userId)) {
                        oldDb
                    } else {
                        creating.countDown()
                        check(publish.await(10, TimeUnit.SECONDS))
                        Room.inMemoryDatabaseBuilder(ctx, LearnRunDatabase::class.java).allowMainThreadQueries().build()
                    }
                }
            provider.open(account.userId)
            val fail = CompletableDeferred<Unit>()
            val tickerStopped = CompletableDeferred<Unit>()
            val source =
                ObserveTodayRunPlan(
                    provider,
                    clock,
                    StageRuleEngineImpl(),
                    OutboxWriter(SeededIdGenerator(29)),
                    ClockTicker(context, clock) {
                        if (provider.currentOrNull() === oldDb) {
                            try {
                                fail.await()
                                error("closed database before publication")
                            } finally {
                                tickerStopped.complete(Unit)
                            }
                        } else {
                            awaitCancellation()
                        }
                    },
                )
            try {
                source().test {
                    assertEquals(StageReadiness.READY, awaitItem().readiness)
                    val switching = async(Dispatchers.IO) { provider.open(RunFixtures.runId(904)) }
                    withContext(Dispatchers.IO) { assertTrue(creating.await(10, TimeUnit.SECONDS)) }
                    assertSame(oldDb, provider.currentOrNull())
                    assertTrue(!oldDb.isOpen)
                    fail.complete(Unit)
                    tickerStopped.await()
                    runCurrent()
                    expectNoEvents()
                    val waitingAt = testScheduler.currentTime
                    publish.countDown()
                    // IO의 실제 게시가 끝날 때까지 테스트 스레드를 잡아 가상 timeout이 앞서지 않게 한다.
                    runBlocking { switching.await() }
                    assertEquals(waitingAt, testScheduler.currentTime)
                    assertLocked(awaitItem(), StageReadiness.NEEDS_ONBOARDING)
                    assertEquals(RunFixtures.runId(904), provider.currentUserId())
                }
            } finally {
                publish.countDown()
                provider.lock()
            }
        }

    @Test
    fun `로그아웃과 계정 전환은 이전 계정의 단계 목표와 ID를 지운다`() =
        runTest {
            seed()
            reader().test {
                val first = awaitItem()
                val other = Id(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000001"))
                account.databases.open(other)
                assertLocked(awaitItem(), StageReadiness.NEEDS_ONBOARDING)
                seed()
                val next = awaitItem()
                assertEquals(StageReadiness.READY, next.readiness)
                assertNotEquals(first.ladderId, next.ladderId)
                assertEquals(
                    other,
                    next.maintenance!!.let {
                        account.db
                            .stageLadderDao()
                            .get(it.ladderId.toString())!!
                            .toDomain()
                            .userId
                    },
                )
                account.databases.lock()
                assertLocked(awaitItem(), StageReadiness.NEEDS_ONBOARDING)
            }
        }

    private suspend fun awaitEvaluation(instant: Instant) {
        while (evaluations.receive() != instant) {
            // Room의 앞선 invalidation 평가를 건너뛰고 이번 tick이 평가될 때까지 기다린다.
        }
    }

    private fun broadcast(action: String) {
        context.sendBroadcast(Intent(action))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun sample(scenario: SampleScenario = SampleScenario.STAGE_WEEK_3X_FRESH): SampleBundle =
        SampleRunGenerator.generate(
            scenario,
            29,
            clock,
            checkNotNull(account.databases.currentUserId()),
        )

    private suspend fun storeLadder(
        sample: SampleBundle,
        axis: Axis,
        first: Int,
        current: Int,
    ): StageLadder {
        val calculator = LadderCalculator()
        val goal =
            when (axis) {
                Axis.DURATION -> Goal(axis, durationMs = 720_000L)
                Axis.DISTANCE -> Goal(axis, distanceMeters = 1_800.0)
                Axis.RECORD -> Goal(axis, distanceMeters = 5_000.0, targetTimeMs = 2_160_000L)
                Axis.WEIGHT -> error("체중 전용 사다리는 없다")
            }
        val profile =
            sample.profile.copy(
                axis = axis,
                goal =
                    when (axis) {
                        Axis.DURATION -> Goal(axis, durationMs = 3_600_000)
                        Axis.DISTANCE -> Goal(axis, distanceMeters = 13_000.0)
                        Axis.RECORD -> Goal(axis, distanceMeters = 5_000.0, targetTimeMs = 1_800_000)
                        Axis.WEIGHT -> error("체중 전용 사다리는 없다")
                    },
                targetDistanceMeters = if (axis == Axis.RECORD) 5_000.0 else null,
            )
        val ladder =
            calculator.create(
                source = if (first == 1) LadderSource.FIRST_ASSESSMENT else LadderSource.REASSESSMENT,
                axis = axis,
                targetDistanceMeters = if (axis == Axis.RECORD) goal.distanceMeters else null,
                firstGoal = goal,
                firstPace = PaceRange(417.0, 447.0),
                firstStageNumber = first,
                basis =
                    LadderBasis(
                        account.userId,
                        ladderReservationId = Id(UUID(0, (axis.ordinal * 100 + first).toLong())),
                        basisMeasurementId = sample.stageState!!.assessmentId,
                    ),
                clock = clock,
                appliedProfileGoal = AppliedProfileGoal.from(axis, profile.goal, profile.targetDistanceMeters),
            )
        val step = calculator.stepAt(ladder, current)!!
        account.db.withTransaction {
            account.db.userProfileDao().upsert(profile.toEntity(null, null))
            account.db.stageLadderDao().insert(ladder.toEntity())
            account.db.stageDao().upsertStage(
                sample.stageState!!
                    .copy(
                        axis = axis,
                        ladderId = ladder.id,
                        firstStageNumber = first,
                        firstStageGoal = goal,
                        currentStageNumber = current,
                        maintenanceGoal = step.maintenanceGoal,
                        challengeGoal = step.challengeGoal,
                        targetPace = step.paceRange,
                    ).toEntity(),
            )
        }
        return ladder
    }

    /** 기존 fixture가 만든 실제 사다리·측정·프로필·guide를 Room에 그대로 넣는다. */
    private suspend fun seed(
        withGuide: Boolean = true,
        bundle: SampleBundle = sample(),
    ): SampleBundle {
        account.db.withTransaction {
            account.db.userProfileDao().upsert(bundle.profile.toEntity(null, null))
            account.db.stageDao().upsertMeasurements(bundle.measurements.map { it.toEntity() })
            account.db.stageDao().upsertReservations(bundle.ladderReservations.map { it.toEntity() })
            bundle.runs.forEach { account.db.runDao().upsertAggregate(it.toAggregate()) }
            bundle.stageLadders.forEach { account.db.stageLadderDao().insert(it.toEntity()) }
            account.db.journeyDao().upsertJourneys(bundle.journeys.map { it.toEntity() })
            if (withGuide) bundle.weeklyRunGuides.forEach { account.db.weeklyRunGuideDao().merge(it.toEntity()) }
            account.db.stageDao().upsertStage(bundle.stageState!!.toEntity())
        }
        return bundle
    }

    private suspend fun completeOnboarding() {
        account.db.onboardingProgressDao().upsert(
            OnboardingProgress
                .start(checkNotNull(account.databases.currentUserId()), now)
                .copy(lastSavedStep = OnboardingStep.COMPLETED, completedAt = now)
                .toEntity(null),
        )
    }

    private fun assertLocked(
        plan: TodayRunPlan,
        readiness: StageReadiness,
    ) {
        assertEquals(readiness, plan.readiness)
        assertEquals(TodayRunPlan(plan.version, readiness), plan)
    }
}
