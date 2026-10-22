package com.learnrun.core.data.stage

import android.content.Context
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.RepositoryFixtures
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.stage.room.StageRuleCursorEntity
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.data.stage.usecase.ObserveTodayRunPlan
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.assessment.AssessmentPlanFactory
import com.learnrun.core.domain.assessment.ReservationPolicy
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.GoalChangeField
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.GoalChangeStatus
import com.learnrun.core.domain.model.GoalChangeValue
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.StageRuleEngine
import com.learnrun.core.domain.port.StartDecision
import com.learnrun.core.domain.stage.DefaultLadderReplacementRule
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.ReservationCheck
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import com.learnrun.core.domain.stage.model.ChallengeAvailability
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageLadder
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.WeeklyPreparationContext
import com.learnrun.core.fixtures.SampleBundle
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ObserveStageReplacementTest {
    private lateinit var account: TestAccount
    private lateinit var sample: SampleBundle
    private lateinit var reserved: LadderReservation
    private val clock = FixedClock(Instant.parse("2026-10-19T00:00:00Z"), RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(74)
    private val outbox = OutboxWriter(ids)
    private val engine = StageRuleEngineImpl()
    private val week = LocalDate.of(2026, 10, 19)
    private val owner get() = account.userId.toString()

    @Before
    fun setUp() {
        account = TestAccount.open()
    }

    @After
    fun tearDown() = account.close()

    @Test
    fun `조회는 선택한 목표와 페이스를 미리 보여 주고 WATCH 출발에서 한 번 적용한다`() =
        runTest {
            seed()
            val before = rows()
            val reader = reader()
            val plan = reader().first()
            assertEquals(sample.stageState!!.ladderId, plan.ladderId)
            assertEquals(sample.stageState!!.currentStageNumber, plan.currentStageNumber)
            val preview = checkNotNull(plan.pendingReplacement)
            assertEquals(plan.currentStageNumber!! + 1, preview.newLadderStartStage)
            assertEquals(reserved.selectedFirstGoal, preview.firstGoal)
            assertEquals(reserved.recommendedPace, preview.firstPaceRange)
            assertFalse(plan.reselectionRequired)
            assertEquals(before, rows())
            val repository = StageRepositoryImpl(account.databases, outbox, clock, engine, ids, account.consents(outbox, clock, ids))
            val input =
                RepositoryFixtures.maintenanceStart(RunFixtures.runId(174), clock.now()).copy(
                    mode = RunMode.WATCH,
                    phonePosition = null,
                    selection = RunSelection(RunSlotKind.MAINTENANCE),
                )
            val snapshot = checkNotNull(repository.prepareStart(input).getOrNull())
            assertEquals(preview.newLadderStartStage, snapshot.currentStageNumber)
            assertEquals(preview.firstGoal, snapshot.preparedGoalSnapshot!!.goal)
            val applied = reader().first()
            assertNull(applied.pendingReplacement)
            assertFalse(applied.reselectionRequired)
            assertEquals(LadderReservationStatus.APPLIED, reservation().status)
            assertEquals(applied, reader().first())
            assertEquals(
                1,
                account.db
                    .stageDao()
                    .observeHistory(owner)
                    .first()
                    .size,
            )
        }

    @Test
    fun `같은 주 프로필 무효화는 새 축 목표만 방출하고 주간 안내와 달리기는 보존한다`() =
        runTest {
            seed(withReservation = false)
            clock.advance(Duration.ofDays(2))
            val before = rows()
            val reader = reader()
            reader().test {
                val old = awaitItem()
                saveProfile(sample.profile.copy(axis = Axis.DISTANCE, goal = Goal(Axis.DISTANCE, distanceMeters = 10_000.0)))
                val changed = awaitItem()
                assertEquals(Axis.DISTANCE, changed.axis)
                assertEquals(7, changed.currentStageNumber)
                assertNotEquals(old.ladderId, changed.ladderId)
                val basis = sample.runs.single { it.kind == RunKind.CHALLENGE }.tracking
                assertEquals(basis.distanceMeters, changed.maintenance!!.goal.distanceMeters!!, 0.0)
                assertEquals(changed.ladderId, changed.maintenance!!.ladderId)
                assertEquals(Axis.DISTANCE, changed.maintenance!!.axis)
                assertEquals(7..7, changed.selectableStages)
                assertTrue(changed.lowerStageTargets.isEmpty())
                val challenge = changed.challenge as ChallengeAvailability.Available
                assertEquals(8, challenge.targetStage)
                assertEquals(basis.distanceMeters + 300.0, challenge.goal.distanceMeters!!, 0.0)
                assertEquals(old.weeklyFrequency, changed.weeklyFrequency)
                assertEquals(old.completedRuns, changed.completedRuns)
                assertEquals(old.defaultKind, changed.defaultKind)
                assertEquals(changed, reader().first())
                val after = rows()
                repeat(2) { assertEquals(changed, reader().first()) }
                assertEquals(after, rows())
                assertPreserved(before, "runs", "weekly_run_guides", "weekly_run_guide_runs")
                assertEquals(
                    1,
                    account.db
                        .stageDao()
                        .observeHistory(owner)
                        .first()
                        .size,
                )
                assertEquals(1, account.outbox().size)
            }
        }

    @Test
    fun `같은 축의 목표 변경도 조회에서 한 번 교체하며 이전 목표를 섞지 않는다`() =
        runTest {
            seed(withReservation = false)
            saveProfile(sample.profile.copy(goal = Goal(Axis.DURATION, durationMs = 3_600_000)))
            val reader = reader()
            val plan = reader().first()
            assertEquals(7, plan.currentStageNumber)
            val movingMs =
                sample.runs
                    .single { it.kind == RunKind.CHALLENGE }
                    .tracking.movingMs
            assertEquals(movingMs, plan.maintenance!!.goal.durationMs)
            assertEquals(movingMs + 120_000, (plan.challenge as ChallengeAvailability.Available).goal.durationMs)
            val after = rows()
            assertEquals(plan, reader().first())
            assertEquals(after, rows())
        }

    @Test
    fun `원본 근거 없는 같은 축 목표 수정은 READY 대신 오류를 내고 원본 복원 후 한 번만 교체한다`() =
        runTest {
            seed(withReservation = false)
            val ladder = sample.stageLadders.single()
            val origin = sample.ladderReservations.single()
            assertNull(ladder.appliedProfileGoal)
            assertEquals(ladder.ladderReservationId, origin.id)
            assertEquals(ladder.id, origin.appliedLadderId)
            assertEquals(LadderReservationStatus.APPLIED, origin.status)
            assertNotEquals(ladder.firstStageGoal, origin.goal)
            account.db.openHelper.writableDatabase.execSQL(
                "DELETE FROM ladder_reservations WHERE id = ?",
                arrayOf(origin.id.toString()),
            )
            val edited = sample.profile.copy(goal = Goal(Axis.DURATION, durationMs = 3_600_000))
            assertNotEquals(origin.goal, edited.goal)
            saveProfile(edited)
            assertTrue(
                account.db
                    .goalChangeReservationDao()
                    .listAll(owner)
                    .isEmpty(),
            )
            clock.advance(Duration.ofDays(7))
            val before = rows()
            val reader = reader()
            reader().test {
                val failure = awaitError()
                assertTrue(failure is IllegalStateException)
                assertTrue(failure.message.orEmpty().contains("STAGE_PREPARATION_MISSING_APPLIED_PROFILE_GOAL"))
            }
            assertEquals(before, rows())
            assertEquals(
                edited,
                account.db
                    .userProfileDao()
                    .get(owner)!!
                    .toDomain(),
            )

            account.db.stageDao().upsertReservations(listOf(origin.toEntity()))
            val plan = reader().first()
            val basis = sample.runs.single { it.kind == RunKind.CHALLENGE }
            assertEquals(StageReadiness.READY, plan.readiness)
            assertEquals(sample.stageState!!.currentStageNumber + 1, plan.currentStageNumber)
            assertNotEquals(ladder.id, plan.ladderId)
            assertEquals(basis.tracking.movingMs, plan.maintenance!!.goal.durationMs)
            val replacement =
                account.db
                    .stageLadderDao()
                    .get(plan.ladderId.toString())!!
                    .toDomain()
            assertEquals(edited.goal, replacement.appliedProfileGoal!!.goal)
            assertEquals(
                ladder,
                account.db
                    .stageLadderDao()
                    .get(ladder.id.toString())!!
                    .toDomain(),
            )
            val history =
                account.db
                    .stageDao()
                    .observeHistory(owner)
                    .first()
                    .single()
                    .toDomain()
            assertEquals(ladder.id, history.previousLadderId)
            assertEquals(plan.ladderId, history.newLadderId)
            assertEquals(basis.id, history.referenceRunId)
            assertNull(history.goalChangeReservationId)
            assertTrue(history.profileChangeId != null)
            assertEquals(1, account.outbox().size)
            val after = rows()
            val repository = StageRepositoryImpl(account.databases, outbox, clock, engine, ids)
            repeat(2) {
                assertEquals(plan, reader().first())
                val prepared =
                    checkNotNull(
                        repository
                            .prepareStart(
                                RepositoryFixtures.maintenanceStart(RunFixtures.runId(274), clock.now()).copy(
                                    selection = RunSelection(RunSlotKind.MAINTENANCE),
                                ),
                            ).getOrNull(),
                    )
                assertEquals(plan.ladderId, prepared.ladderId)
                assertEquals(plan.maintenance!!.goal, prepared.preparedGoalSnapshot!!.goal)
            }
            assertEquals(after, rows())
        }

    @Test
    fun `원본 적용 예약이 있는 null 스냅샷 조회는 온보딩 이력을 요구하지 않는다`() =
        runTest {
            seed(withReservation = false)
            val ladder = sample.stageLadders.single()
            assertNull(ladder.appliedProfileGoal)
            assertNotEquals(ladder.firstStageGoal, sample.profile.goal)
            assertNull(account.db.onboardingProgressDao().get(owner))
            val before = rows()
            val plan = reader()().first()
            assertEquals(StageReadiness.READY, plan.readiness)
            assertEquals(ladder.id, plan.ladderId)
            assertEquals(sample.stageState!!.currentStageNumber, plan.currentStageNumber)
            assertEquals(sample.stageState!!.maintenanceGoal, plan.maintenance!!.goal)
            assertEquals(before, rows())
        }

    @Test
    fun `A에서 B로 취소된 선택은 A로 돌아와도 안내를 유지하고 재선택하지 않는다`() =
        runTest {
            seed()
            saveProfile(sample.profile.copy(axis = Axis.DISTANCE, goal = Goal(Axis.DISTANCE, distanceMeters = 10_000.0)))
            val reader = reader()
            val changed = reader().first()
            assertTrue(changed.reselectionRequired)
            assertNull(changed.pendingReplacement)
            assertEquals(LadderReservationStatus.CANCELLED, reservation().status)
            saveProfile(sample.profile)
            val returned = reader().first()
            assertTrue(returned.reselectionRequired)
            assertNull(returned.pendingReplacement)
            assertEquals(LadderReservationStatus.CANCELLED, reservation().status)
            assertEquals(returned, reader().first())
        }

    @Test
    fun `저장 순서상 새 미선택 제안 KEEP 새 선택 적용 행은 취소 안내를 지운다`() =
        runTest {
            seed()
            account.db.stageDao().upsertReservations(listOf(reserved.copy(status = LadderReservationStatus.CANCELLED).toEntity()))
            val reader = reader()
            assertTrue(reader().first().reselectionRequired)
            val renewed =
                reserved.copy(
                    id = RunFixtures.runId(274),
                    choice = null,
                    selectedFirstGoal = null,
                    selectedAt = null,
                    status = LadderReservationStatus.AWAITING_SELECTION,
                )
            account.db.stageDao().upsertReservations(listOf(renewed.toEntity()))
            assertFalse(reader().first().reselectionRequired)
            assertNull(reader().first().pendingReplacement)
            for (row in listOf(
                renewed.copy(status = LadderReservationStatus.CANCELLED),
                renewed.copy(
                    choice = LadderChoice.KEEP,
                    selectedFirstGoal = reserved.selectedFirstGoal,
                    selectedAt = reserved.selectedAt,
                    status = LadderReservationStatus.KEPT,
                ),
                reserved.copy(id = renewed.id),
                renewed.copy(
                    choice = LadderChoice.DEFAULT,
                    selectedFirstGoal = reserved.selectedFirstGoal,
                    selectedAt = reserved.selectedAt,
                    status = LadderReservationStatus.APPLIED,
                    appliedLadderId = sample.stageState!!.ladderId,
                    startStageNumber = 1,
                    appliedAt = clock.now(),
                    appliedWeek = week,
                ),
            )) {
                account.db.stageDao().upsertReservations(listOf(row.toEntity()))
                assertFalse(reader().first().reselectionRequired)
            }
        }

    @Test
    fun `미선택 제안과 KEEP은 프로필 불일치만으로 취소하지 않는다`() =
        runTest {
            seed()
            for (status in listOf(LadderReservationStatus.AWAITING_SELECTION, LadderReservationStatus.KEPT)) {
                val row =
                    reserved.copy(
                        status = status,
                        choice = if (status == LadderReservationStatus.KEPT) LadderChoice.KEEP else null,
                        selectedFirstGoal = if (status == LadderReservationStatus.KEPT) reserved.selectedFirstGoal else null,
                        selectedAt = if (status == LadderReservationStatus.KEPT) reserved.selectedAt else null,
                        goal = Goal(Axis.DURATION, durationMs = 3_600_000),
                    )
                account.db.stageDao().upsertReservations(listOf(row.toEntity()))
                val plan = reader()().first()
                assertEquals(row, reservation())
                assertFalse(plan.reselectionRequired)
                assertNull(plan.pendingReplacement)
            }
        }

    @Test
    fun `새 미선택 제안은 앞선 선택 예약을 보존하고 그 선택의 미리보기를 유지한다`() =
        runTest {
            seed()
            val proposal =
                reserved.copy(
                    id = RunFixtures.runId(374),
                    choice = null,
                    selectedFirstGoal = null,
                    selectedAt = null,
                    status = LadderReservationStatus.AWAITING_SELECTION,
                )
            val stored =
                account.db
                    .stageDao()
                    .listReservations(owner)
                    .map { it.toDomain() }
            val updates = ReservationPolicy.onNewProposal(stored, proposal)
            account.db.stageDao().upsertReservations(updates.map { it.toEntity() })
            val plan = reader()().first()
            assertEquals(reserved, reservation())
            assertEquals(reserved.selectedFirstGoal, plan.pendingReplacement!!.firstGoal)
            assertFalse(plan.reselectionRequired)
        }

    @Test
    fun `주간 빈도만 변경하면 예약 미리보기와 기존 주 안내를 유지한다`() =
        runTest {
            seed()
            val before = rows()
            saveProfile(sample.profile.copy(weeklyFrequency = 4))
            val plan = reader()().first()
            assertEquals(3, plan.weeklyFrequency)
            assertEquals(2, plan.completedRuns)
            assertEquals(reserved.selectedFirstGoal, plan.pendingReplacement!!.firstGoal)
            assertFalse(plan.reselectionRequired)
            assertEquals(reserved, reservation())
            assertPreserved(before, "stage_states", "stage_ladders", "weekly_run_guides", "weekly_run_guide_runs", "outbox")
        }

    @Test
    fun `기존 축 목표 빈도 예약은 만기 월요일에 적용하고 이전 주 안내는 보존한다`() =
        runTest {
            seed()
            val guide = account.db.weeklyRunGuideDao().get(owner, week)
            val values =
                listOf(
                    GoalChangeValue.AxisValue(Axis.DURATION) to GoalChangeValue.AxisValue(Axis.DISTANCE),
                    GoalChangeValue.GoalValue(checkNotNull(sample.profile.goal)) to
                        GoalChangeValue.GoalValue(Goal(Axis.DISTANCE, distanceMeters = 10_000.0)),
                    GoalChangeValue.WeeklyFrequency(3) to GoalChangeValue.WeeklyFrequency(4),
                )
            val changes =
                values.mapIndexed { index, (previous, next) ->
                    GoalChangeReservation(
                        RunFixtures.runId(474 + index),
                        account.userId,
                        next.field,
                        previous,
                        next,
                        clock.now(),
                        week.plusWeeks(1),
                        clock.zoneId(),
                        GoalChangeStatus.PENDING,
                        null,
                        null,
                    )
                }
            account.db.goalChangeReservationDao().upsertAll(changes.map { it.toEntity() })
            val reader = reader()
            assertEquals(reserved.selectedFirstGoal, reader().first().pendingReplacement!!.firstGoal)
            assertTrue(
                account.db
                    .goalChangeReservationDao()
                    .listAll(owner)
                    .all { it.status == GoalChangeStatus.PENDING },
            )
            clock.advance(Duration.ofDays(7))
            val due = reader().first()
            assertEquals(Axis.DISTANCE, due.axis)
            assertEquals(7, due.currentStageNumber)
            assertEquals(4, due.weeklyFrequency)
            assertEquals(0, due.completedRuns)
            assertTrue(due.reselectionRequired)
            assertNull(due.pendingReplacement)
            assertEquals(guide, account.db.weeklyRunGuideDao().get(owner, week))
            val stored = account.db.goalChangeReservationDao().listAll(owner)
            assertTrue(stored.all { it.status == GoalChangeStatus.APPLIED })
            val history =
                account.db
                    .stageDao()
                    .observeHistory(owner)
                    .first()
                    .single()
                    .toDomain()
            assertEquals(changes.single { it.field == GoalChangeField.GOAL }.id, history.goalChangeReservationId)
            assertNull(history.profileChangeId)
            val after = rows()
            assertEquals(due, reader().first())
            assertEquals(after, rows())
        }

    @Test
    fun `RECORD의 null 프로필 목표는 저장된 거리 목표와 같아 교체나 취소를 만들지 않는다`() =
        runTest {
            seed(withReservation = false)
            val profile = sample.profile.copy(axis = Axis.RECORD, goal = null, targetDistanceMeters = 5_000.0)
            val canonical = checkNotNull(AssessmentPlanFactory.goalOf(profile))
            val old = sample.stageLadders.single()
            val ladder =
                old.copy(
                    axis = Axis.RECORD,
                    targetDistanceMeters = 5_000.0,
                    firstStageGoal = Goal(Axis.RECORD, distanceMeters = 5_000.0, targetTimeMs = 2_160_000),
                    appliedProfileGoal = AppliedProfileGoal.from(Axis.RECORD, canonical, 5_000.0),
                )
            val state = sample.stageState!!
            val step = checkNotNull(LadderCalculator().stepAt(ladder, state.currentStageNumber))
            replaceFixtureLadder(ladder)
            account.db.stageDao().upsertStage(
                state
                    .copy(
                        axis = Axis.RECORD,
                        firstStageGoal = ladder.firstStageGoal,
                        maintenanceGoal = step.maintenanceGoal,
                        challengeGoal = step.challengeGoal,
                        targetPace = step.paceRange,
                    ).toEntity(),
            )
            saveProfile(profile)
            reserved =
                reserved.copy(
                    axis = Axis.RECORD,
                    goal = canonical,
                    recommendedFirstGoal = Goal(Axis.RECORD, distanceMeters = 5_000.0, targetTimeMs = 1_800_000),
                    selectedFirstGoal = Goal(Axis.RECORD, distanceMeters = 5_000.0, targetTimeMs = 1_920_000),
                )
            account.db.stageDao().upsertReservations(listOf(reserved.toEntity()))
            assertEquals(ReservationCheck.Keep, DefaultLadderReplacementRule().checkReservation(reserved, Axis.RECORD, null, 5_000.0))
            val before = rows()
            val reader = reader()
            assertEquals(ladder.id, reader().first().ladderId)
            assertEquals(reserved.selectedFirstGoal, reader().first().pendingReplacement!!.firstGoal)
            assertFalse(reader().first().reselectionRequired)
            assertEquals(before, rows())
            // 이전 버전의 사다리는 적용 예약에서 같은 정규화된 프로필 목표를 복원한다.
            replaceFixtureLadder(ladder.copy(appliedProfileGoal = null))
            val origin =
                sample.ladderReservations.single().copy(
                    axis = Axis.RECORD,
                    goal = canonical,
                    recommendedFirstGoal = ladder.firstStageGoal,
                    selectedFirstGoal = ladder.firstStageGoal,
                )
            account.db.stageDao().upsertReservations(listOf(origin.toEntity()))
            val kept = reserved.copy(status = LadderReservationStatus.KEPT, choice = LadderChoice.KEEP)
            account.db.stageDao().upsertReservations(listOf(kept.toEntity()))
            assertEquals(ladder.id, reader().first().ladderId)
            assertEquals(kept, reservation())
            assertNull(reader().first().pendingReplacement)
            assertTrue(account.outbox().isEmpty())
        }

    @Test
    fun `DURATION의 명시적인 미설정 목표는 측정 상세와 원본 예약 없이도 재조회 때 보존한다`() =
        runTest {
            seed(withReservation = false)
            val ladder = sample.stageLadders.single().copy(appliedProfileGoal = AppliedProfileGoal.from(Axis.DURATION, null))
            replaceFixtureLadder(ladder)
            saveProfile(sample.profile.copy(goal = null))
            account.db.openHelper.writableDatabase
                .execSQL("DELETE FROM measurement_results")
            assertTrue(
                account.db
                    .stageDao()
                    .listReservations(owner)
                    .isEmpty(),
            )
            val before = rows()
            val plan = reader()().first()
            assertEquals(ladder.id, plan.ladderId)
            assertNull(plan.pendingReplacement)
            assertFalse(plan.reselectionRequired)
            assertEquals(before, rows())
        }

    @Test
    fun `교체 조회의 outbox 오류는 사다리 취소 이력과 주간 평가를 모두 롤백한다`() =
        runTest {
            seed()
            saveProfile(sample.profile.copy(axis = Axis.DISTANCE, goal = Goal(Axis.DISTANCE, distanceMeters = 10_000.0)))
            clock.advance(Duration.ofDays(7))
            val before = rows()
            account.failOn("outbox")
            reader()().test { assertTrue(awaitError() is android.database.sqlite.SQLiteException) }
            assertEquals(before, rows())
            account.clearFailures("outbox")
            assertTrue(reader()().first().reselectionRequired)
        }

    @Test
    fun `잘못된 준비 결과는 잠금 계획이나 일부 저장값을 남기지 않는다`() =
        runTest {
            seed()
            val invalid =
                object : StageRuleEngine by engine {
                    override fun prepare(
                        state: StageState?,
                        reservations: List<LadderReservation>,
                        clock: Clock,
                        weekly: WeeklyPreparationContext,
                    ): StartDecision =
                        engine.prepare(state, reservations, clock, weekly).let {
                            it.copy(stageState = it.stageState!!.copy(weeklyCompletedRuns = -1))
                        }
                }
            val before = rows()
            reader(invalid)().test { assertTrue(awaitError() is IllegalStateException) }
            assertEquals(before, rows())
        }

    private fun reader(rules: StageRuleEngine = engine) =
        ObserveTodayRunPlan(
            account.databases,
            clock,
            rules,
            outbox,
            ClockTicker(ApplicationProvider.getApplicationContext<Context>(), clock) { awaitCancellation() },
        )

    private suspend fun saveProfile(profile: UserProfile) = account.db.userProfileDao().upsert(profile.toEntity(null, null))

    private suspend fun reservation() =
        account.db
            .stageDao()
            .getReservation(reserved.id.toString())!!
            .toDomain()

    private suspend fun replaceFixtureLadder(ladder: StageLadder) {
        account.db.withTransaction {
            account.db.openHelper.writableDatabase
                .execSQL("DELETE FROM stage_ladders WHERE id = ?", arrayOf(ladder.id.toString()))
            account.db.stageLadderDao().insert(ladder.toEntity())
        }
    }

    private suspend fun seed(withReservation: Boolean = true) {
        sample = SampleRunGenerator.generate(SampleScenario.STAGE_SECOND_RUN_CHALLENGE_PASS, 74, clock, account.userId)
        val reassessment = SampleRunGenerator.generate(SampleScenario.STAGE_LATE_OLD_LADDER_PASS, 174, clock, account.userId)
        val measurement = reassessment.measurements.single { it.type == MeasurementType.REASSESSMENT }
        reserved =
            reassessment.ladderReservations.single { it.measurementId == measurement.id }.copy(
                goal = sample.profile.goal,
                choice = LadderChoice.EASIER,
                recommendedFirstGoal = Goal(Axis.DURATION, durationMs = 1_440_000),
                selectedFirstGoal = Goal(Axis.DURATION, durationMs = 1_020_000),
                recommendedPace = PaceRange(403.0, 433.0),
                boundary = ReservationBoundary.NEXT_STAGE_RUN,
                status = LadderReservationStatus.RESERVED,
                appliedLadderId = null,
                startStageNumber = null,
                appliedAt = null,
                appliedWeek = null,
            )
        account.db.withTransaction {
            saveProfile(sample.profile)
            account.db.stageDao().upsertMeasurements((sample.measurements + measurement).map { it.toEntity() })
            account.db.stageDao().upsertReservations(
                (sample.ladderReservations + if (withReservation) listOf(reserved) else emptyList())
                    .map { it.toEntity() },
            )
            (sample.runs + reassessment.runs.single { it.id == measurement.runId }).forEach {
                account.db.runDao().upsertAggregate(it.toAggregate())
            }
            sample.stageLadders.forEach { account.db.stageLadderDao().insert(it.toEntity()) }
            sample.weeklyRunGuides.forEach { account.db.weeklyRunGuideDao().merge(it.toEntity()) }
            account.db.stageDao().upsertStage(sample.stageState!!.toEntity())
            account.db.stageRuleCursorDao().upsert(StageRuleCursorEntity(owner, clock.now(), week, clock.zoneId()))
        }
    }

    private fun rows(): Map<String, List<List<String?>>> =
        listOf(
            "user_profiles",
            "goal_change_reservations",
            "stage_states",
            "measurement_results",
            "stage_ladders",
            "ladder_reservations",
            "ladder_replacement_history",
            "weekly_run_guides",
            "weekly_run_guide_runs",
            "stage_rule_cursor",
            "runs",
            "outbox",
        ).associateWith { table ->
            account.db.openHelper.readableDatabase.query("SELECT * FROM $table ORDER BY rowid").use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        add(
                            (0 until cursor.columnCount).map { if (cursor.isNull(it)) null else cursor.getString(it) },
                        )
                    }
                }
            }
        }

    private fun assertPreserved(
        before: Map<String, List<List<String?>>>,
        vararg tables: String,
    ) {
        val after = rows()
        tables.forEach { assertEquals(it, before.getValue(it), after.getValue(it)) }
    }
}
