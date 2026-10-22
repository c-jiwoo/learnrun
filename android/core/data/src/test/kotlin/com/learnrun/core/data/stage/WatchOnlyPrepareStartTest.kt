package com.learnrun.core.data.stage

import android.content.Context
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.entity.OutboxKind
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
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReplacementReason
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.StageRuleEngine
import com.learnrun.core.domain.port.StartDecision
import com.learnrun.core.domain.port.StartRequest
import com.learnrun.core.domain.stage.DefaultLadderReplacementRule
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.ReservationCheck
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.WeekCalendar
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.ReplacementPreparationContext
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageSelection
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

/** T069: 실제 Room과 규칙 엔진으로 T072·T073의 출발 교체 계약을 먼저 고정한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WatchOnlyPrepareStartTest {
    private lateinit var account: TestAccount
    private lateinit var repository: StageRepositoryImpl
    private lateinit var sample: SampleBundle
    private lateinit var reserved: LadderReservation
    private val clock = FixedClock(Instant.parse("2026-10-19T00:00:00Z"), RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(69)
    private val outbox = OutboxWriter(ids)
    private val engine = StageRuleEngineImpl()
    private val week = LocalDate.of(2026, 10, 19)
    private val owner get() = account.userId.toString()

    @Before
    fun setUp() {
        account = TestAccount.open()
        repository = StageRepositoryImpl(account.databases, outbox, clock, engine, ids, account.consents(outbox, clock, ids))
    }

    @After
    fun tearDown() = account.close()

    @Test
    fun `WATCH 출발은 예약한 목표 그대로 교체하고 휴대폰 run 없이 새 snapshot을 반환한다`() =
        runTest {
            seed()
            val before = rows()
            val input = request()
            val prepared = prepareSuccessfully(input)
            assertApplied(prepared)
            assertEquals(input.runId, prepared.runId)
            assertNull(account.db.runDao().getAggregate(input.runId.toString()))
            assertPreserved(before, "user_profiles", "runs", "weekly_run_guides", "weekly_run_guide_runs")
            assertTrue(account.outbox().isNotEmpty())
            assertTrue(account.outbox().none { it.kind == OutboxKind.RUN })
        }

    @Test
    fun `같은 WATCH draft를 다시 준비해도 교체 이력과 단계와 outbox가 늘지 않는다`() =
        runTest {
            seed()
            val input = request()
            val first = prepareSuccessfully(input)
            assertApplied(first)
            val afterFirst = rows()
            assertEquals(first, prepareSuccessfully(input))
            assertEquals(afterFirst, rows())
            assertEquals(
                1,
                account.db
                    .stageDao()
                    .observeHistory(owner)
                    .first()
                    .size,
            )
            assertNull(account.db.runDao().getAggregate(input.runId.toString()))
        }

    @Test
    fun `PHONE 출발도 WATCH와 같은 경계에서 예약을 적용하고 도전 선택을 새 사다리로 해석한다`() =
        runTest {
            seed()
            val before = rows()
            val input =
                request().copy(
                    mode = RunMode.PHONE,
                    phonePosition = PhonePosition.ARMBAND,
                    kind = RunKind.CHALLENGE,
                    selection = RunSelection(RunSlotKind.CHALLENGE, StageSelection.Lower(5)),
                )
            val prepared = prepareSuccessfully(input)
            assertApplied(prepared, challenge = true)
            assertPreserved(before, "runs", "weekly_run_guides", "weekly_run_guide_runs")
            assertNull(account.db.runDao().getAggregate(input.runId.toString()))
        }

    @Test
    fun `동일한 별도 Room에서 PHONE과 WATCH 기록 유지는 같은 교체 목표와 저장 결과를 만든다`() =
        runTest {
            assertPhoneWatchEquivalent(RunKind.MAINTENANCE, RunSelection(RunSlotKind.MAINTENANCE))
        }

    @Test
    fun `명시적 인터벌 선택도 PHONE과 WATCH에서 같은 재측정 교체를 적용한다`() =
        runTest {
            assertPhoneWatchEquivalent(RunKind.INTERVAL, RunSelection(RunSlotKind.INTERVAL))
        }

    @Test
    fun `교체 후 범위를 벗어난 인터벌 낮은 단계 선택은 모든 쓰기를 롤백한다`() =
        runTest {
            seed()
            val before = rows()
            val result =
                repository.prepareStart(
                    request().copy(
                        kind = RunKind.INTERVAL,
                        selection = RunSelection(RunSlotKind.INTERVAL, StageSelection.Lower(5)),
                    ),
                )
            assertEquals(DomainResult.Failure(DomainError.Validation("SELECTION_STALE")), result)
            assertEquals(before, rows())
        }

    @Test
    fun `동일한 별도 Room에서 PHONE과 WATCH 도전은 낮은 단계 선택을 새 사다리 도전으로 정규화한다`() =
        runTest {
            assertPhoneWatchEquivalent(RunKind.CHALLENGE, RunSelection(RunSlotKind.CHALLENGE, StageSelection.Lower(5)))
        }

    @Test
    fun `교체 결과가 저장된 사다리를 가리키면 그 목표로 출발하고 새 측정 포인터를 보존한다`() =
        runTest {
            seed()
            val measurement =
                account.db
                    .stageDao()
                    .getMeasurement(reserved.measurementId.toString())!!
                    .toDomain()
            val decision =
                engine.prepare(
                    sample.stageState,
                    sample.ladderReservations + reserved,
                    clock,
                    WeeklyPreparationContext(
                        weeklyFrequency = sample.profile.weeklyFrequency!!,
                        guide = sample.weeklyRunGuides.single(),
                        replacement =
                            ReplacementPreparationContext(
                                profile = sample.profile,
                                ladder = sample.stageLadders.single(),
                                goalChanges = emptyList(),
                                runs = sample.runs,
                                measurements = sample.measurements + measurement,
                                applyReassessment = true,
                            ),
                    ),
                )
            val savedLadder = requireNotNull(decision.newLadder)
            account.db.stageLadderDao().insert(savedLadder.toEntity())
            // 기존 port 구현은 이미 저장된 사다리의 식별자만 교체 결과로 반환할 수 있다.
            val storedLadderEngine =
                object : StageRuleEngine by engine {
                    override fun prepare(
                        state: StageState?,
                        reservations: List<LadderReservation>,
                        clock: Clock,
                        weekly: WeeklyPreparationContext,
                    ): StartDecision =
                        if (state?.ladderId == savedLadder.id) {
                            engine.prepare(state, reservations, clock, weekly)
                        } else {
                            decision.copy(newLadder = null)
                        }
                }
            repository =
                StageRepositoryImpl(account.databases, outbox, clock, storedLadderEngine, ids, account.consents(outbox, clock, ids))
            val before = rows()
            val input = request().copy(mode = RunMode.PHONE, phonePosition = PhonePosition.ARMBAND)
            val prepared = prepareSuccessfully(input)
            assertApplied(prepared)
            assertPreserved(before, "runs", "weekly_run_guides", "weekly_run_guide_runs")
            val after = rows()
            assertEquals(prepared, prepareSuccessfully(input))
            assertEquals(after, rows())
            assertNull(account.db.runDao().getAggregate(input.runId.toString()))
        }

    @Test
    fun `PHONE과 WATCH 측정 준비는 예약과 사다리와 모든 저장값을 바꾸지 않는다`() =
        runTest {
            seed()
            val before = rows()
            for (mode in listOf(RunMode.PHONE, RunMode.WATCH)) {
                val input =
                    request().copy(
                        mode = mode,
                        phonePosition = if (mode == RunMode.PHONE) PhonePosition.ARMBAND else null,
                        kind = RunKind.ASSESSMENT,
                        selection = null,
                        checkIn = null,
                        goalSnapshot =
                            GoalSnapshot(
                                GoalSnapshotKind.ASSESSMENT,
                                null,
                                null,
                                null,
                                AssessmentConfiguration.COMFORTABLE,
                                5_400_000,
                            ),
                    )
                val prepared = prepareSuccessfully(input)
                assertNull(prepared.ladderId)
                assertNull(prepared.currentStageNumber)
                assertNull(prepared.selectedStageNumber)
                assertNull(prepared.challengeStageNumber)
                assertNull(prepared.challengeGoal)
                assertNull(prepared.targetPace)
                assertNull(prepared.preparedGoalSnapshot)
                assertEquals(before, rows())
            }
        }

    @Test
    fun `출발 전 계획 조회는 기존 단계를 보여 주고 재측정 예약을 적용하지 않는다`() =
        runTest {
            seed()
            val before = rows()
            val context = ApplicationProvider.getApplicationContext<Context>()
            val reader = ObserveTodayRunPlan(account.databases, clock, engine, outbox, ClockTicker(context, clock) { awaitCancellation() })
            val plan = reader().first()
            assertEquals(sample.stageState!!.currentStageNumber, plan.currentStageNumber)
            assertEquals(sample.stageState!!.ladderId, plan.ladderId)
            // 미리보기 연결은 T074 범위다. 제공되는 경우에도 선택한 값을 다시 계산하지 않는다.
            plan.pendingReplacement?.let {
                assertEquals(sample.stageState!!.currentStageNumber + 1, it.newLadderStartStage)
                assertEquals(reserved.selectedFirstGoal, it.firstGoal)
                assertEquals(reserved.recommendedPace, it.firstPaceRange)
            }
            assertEquals(before, rows())
        }

    @Test
    fun `교체 전에는 유효했던 Lower 선택은 새 사다리에서 거절하고 월요일 평가까지 모두 롤백한다`() =
        runTest {
            seed()
            val oldLower = sample.stageState!!.currentStageNumber - 1
            clock.advance(Duration.ofDays(7))
            val before = rows()
            val input = request().copy(selection = RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(oldLower)))
            assertEquals(DomainResult.Failure(DomainError.Validation("SELECTION_STALE")), repository.prepareStart(input))
            assertEquals(before, rows())
            assertNull(account.db.weeklyRunGuideDao().get(owner, week.plusWeeks(1)))
        }

    @Test
    fun `범위 밖 Lower 선택 실패는 예약 사다리 이력 주간 안내 cursor outbox를 모두 보존한다`() =
        runTest {
            seed()
            clock.advance(Duration.ofDays(7))
            val before = rows()
            val input = request().copy(selection = RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(0)))
            assertEquals(DomainResult.Failure(DomainError.Validation("SELECTION_STALE")), repository.prepareStart(input))
            assertEquals(before, rows())
        }

    @Test
    fun `유효하지 않은 snapshot은 교체와 주간 평가를 저장하지 않고 실패한다`() =
        runTest {
            seed()
            clock.advance(Duration.ofDays(7))
            val before = rows()
            val input = request().let { it.copy(startSnapshot = it.startSnapshot!!.copy(weightKg = 0.0)) }
            val result = repository.prepareStart(input)
            assertTrue("snapshot 검증 실패가 필요하다: $result", result is DomainResult.Failure)
            assertEquals(before, rows())
        }

    @Test
    fun `outbox 저장 실패는 WATCH 교체의 모든 쓰기를 롤백하고 재시도할 예약을 남긴다`() =
        runTest {
            seed()
            clock.advance(Duration.ofDays(7))
            val before = rows()
            account.failOn("outbox")
            val input = request()
            assertEquals(DomainResult.Failure(DomainError.Unavailable()), repository.prepareStart(input))
            assertEquals(before, rows())
            account.clearFailures("outbox")
            assertApplied(prepareSuccessfully(input))
        }

    private fun request(): StartRequest =
        RepositoryFixtures.maintenanceStart(RunFixtures.runId(169), clock.now()).copy(
            mode = RunMode.WATCH,
            phonePosition = null,
            startedAt = null,
            selection = RunSelection(RunSlotKind.MAINTENANCE),
            preparedPlanVersion = 1,
        )

    private suspend fun prepareSuccessfully(input: StartRequest): RunStartSnapshot {
        val result = repository.prepareStart(input)
        assertTrue("출발 snapshot을 반환해야 한다: $result", result is DomainResult.Success)
        return requireNotNull(result.getOrNull())
    }

    private suspend fun assertPhoneWatchEquivalent(
        kind: RunKind,
        selection: RunSelection,
    ) {
        val phoneAccount = TestAccount.open()
        try {
            seed()
            seed(phoneAccount)
            val before = rows()
            assertEquals(before, rows(phoneAccount))
            val phoneIds = SeededIdGenerator(69)
            val phoneOutbox = OutboxWriter(phoneIds)
            val phoneRepository =
                StageRepositoryImpl(
                    phoneAccount.databases,
                    phoneOutbox,
                    clock,
                    engine,
                    phoneIds,
                    phoneAccount.consents(phoneOutbox, clock, phoneIds),
                )
            val watchInput = request().copy(kind = kind, selection = selection)
            val phoneInput = watchInput.copy(mode = RunMode.PHONE, phonePosition = PhonePosition.ARMBAND)
            val watchSnapshot = prepareSuccessfully(watchInput)
            assertApplied(watchSnapshot, challenge = kind == RunKind.CHALLENGE)
            assertEquals(DomainResult.Success(watchSnapshot), phoneRepository.prepareStart(phoneInput))
            val after = rows()
            assertEquals(after, rows(phoneAccount))
            assertPreserved(before, "user_profiles", "runs", "weekly_run_guides", "weekly_run_guide_runs")
            assertNull(account.db.runDao().getAggregate(watchInput.runId.toString()))
            assertNull(phoneAccount.db.runDao().getAggregate(phoneInput.runId.toString()))
            assertEquals(1, account.outbox().size)
            assertTrue(account.outbox().none { it.kind == OutboxKind.RUN })
            assertEquals(watchSnapshot, prepareSuccessfully(watchInput))
            assertEquals(DomainResult.Success(watchSnapshot), phoneRepository.prepareStart(phoneInput))
            assertEquals(after, rows())
            assertEquals(after, rows(phoneAccount))
        } finally {
            phoneAccount.close()
        }
    }

    private suspend fun seed(target: TestAccount = account) {
        sample = SampleRunGenerator.generate(SampleScenario.STAGE_SECOND_RUN_CHALLENGE_PASS, 69, clock, target.userId)
        val reassessment = SampleRunGenerator.generate(SampleScenario.STAGE_LATE_OLD_LADDER_PASS, 169, clock, target.userId)
        val measurement = reassessment.measurements.single { it.type == MeasurementType.REASSESSMENT }
        val measuredRun = reassessment.runs.single { it.id == measurement.runId }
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
        assertTrue(measurement.valid)
        assertTrue(measurement.validate() is DomainResult.Success)
        assertTrue(measuredRun.validate() is DomainResult.Success)
        assertTrue(reserved.validate() is DomainResult.Success)
        assertEquals(
            ReservationCheck.Keep,
            DefaultLadderReplacementRule().checkReservation(
                reserved,
                sample.profile.axis!!,
                sample.profile.goal,
                sample.profile.targetDistanceMeters,
            ),
        )
        assertNotEquals(reserved.recommendedFirstGoal, reserved.selectedFirstGoal)
        assertNotEquals(sample.stageState!!.maintenanceGoal, reserved.selectedFirstGoal)
        assertEquals(2, sample.weeklyRunGuides.single().completedRuns)
        target.db.withTransaction {
            target.db.userProfileDao().upsert(sample.profile.toEntity(null, null))
            target.db.stageDao().upsertMeasurements((sample.measurements + measurement).map { it.toEntity() })
            target.db.stageDao().upsertReservations((sample.ladderReservations + reserved).map { it.toEntity() })
            (sample.runs + measuredRun).forEach { target.db.runDao().upsertAggregate(it.toAggregate()) }
            sample.stageLadders.forEach { target.db.stageLadderDao().insert(it.toEntity()) }
            sample.weeklyRunGuides.forEach { target.db.weeklyRunGuideDao().merge(it.toEntity()) }
            target.db.stageDao().upsertStage(sample.stageState!!.toEntity())
            target.db.stageRuleCursorDao().upsert(StageRuleCursorEntity(target.userId.toString(), clock.now(), week, clock.zoneId()))
        }
    }

    private suspend fun assertApplied(
        snapshot: RunStartSnapshot,
        challenge: Boolean = false,
    ) {
        val previous = sample.stageState!!
        val start = previous.currentStageNumber + 1
        assertEquals(start, snapshot.currentStageNumber)
        assertEquals(start, snapshot.selectedStageNumber)
        assertNotEquals(previous.ladderId, snapshot.ladderId)
        val state =
            account.db
                .stageDao()
                .getStage(owner)!!
                .toDomain()
        val ladder =
            account.db
                .stageLadderDao()
                .get(snapshot.ladderId.toString())!!
                .toDomain()
        val applied =
            account.db
                .stageDao()
                .getReservation(reserved.id.toString())!!
                .toDomain()
        assertEquals(LadderSource.REASSESSMENT, ladder.source)
        assertEquals(reserved.id, ladder.ladderReservationId)
        assertEquals(reserved.measurementId, ladder.basisMeasurementId)
        assertEquals(start, ladder.firstStageNumber)
        assertEquals(reserved.selectedFirstGoal, ladder.firstStageGoal)
        assertEquals(reserved.recommendedPace, ladder.firstPaceRange)
        assertEquals(
            reserved.copy(
                status = LadderReservationStatus.APPLIED,
                appliedLadderId = ladder.id,
                startStageNumber = start,
                appliedAt = clock.now(),
                appliedWeek = WeekCalendar.weekOf(clock.now(), clock.zoneId()),
            ),
            applied,
        )
        assertEquals(ladder.id, state.ladderId)
        assertEquals(start, state.currentStageNumber)
        assertEquals(start, state.firstStageNumber)
        assertEquals(reserved.selectedFirstGoal, state.firstStageGoal)
        assertEquals(reserved.selectedFirstGoal, state.maintenanceGoal)
        assertEquals(reserved.recommendedPace, state.targetPace)
        assertEquals(reserved.measurementId, state.assessmentId)
        assertEquals(clock.now(), state.reachedAt)
        assertEquals(WeekCalendar.weekOf(clock.now(), clock.zoneId()), state.belongingWeek)
        assertEquals(state.belongingWeek, snapshot.belongingWeek)
        assertEquals(state.axis, snapshot.axis)
        assertEquals(if (state.belongingWeek == week) 2 else 0, state.weeklyCompletedRuns)
        val targetStage = if (challenge) start + 1 else start
        val target = requireNotNull(LadderCalculator().stepAt(ladder, targetStage))
        val goal = requireNotNull(snapshot.preparedGoalSnapshot)
        assertEquals(GoalSnapshotKind.STAGE, goal.kind)
        assertEquals(ladder.id, goal.ladderId)
        assertEquals(targetStage, goal.stageNumber)
        assertEquals(target.maintenanceGoal, goal.goal)
        assertEquals(target.paceRange, snapshot.targetPace)
        assertEquals(if (challenge) start + 1 else null, snapshot.challengeStageNumber)
        assertEquals(if (challenge) target.maintenanceGoal else null, snapshot.challengeGoal)
        val history =
            account.db
                .stageDao()
                .observeHistory(owner)
                .first()
                .single()
                .toDomain()
        assertEquals(previous.ladderId, history.previousLadderId)
        assertEquals(ladder.id, history.newLadderId)
        assertEquals(LadderReplacementReason.REASSESSMENT, history.reason)
        assertEquals(previous.currentStageNumber, history.previousLastStageNumber)
        assertEquals(start, history.newStartStageNumber)
        assertEquals(reserved.selectedFirstGoal, history.newGoal)
        assertEquals(reserved.selectedAt, history.selectedAt)
        assertEquals(clock.now(), history.appliedAt)
        assertEquals(applied.appliedWeek, history.appliedWeek)
        assertEquals(
            account.db
                .stageDao()
                .getMeasurement(reserved.measurementId.toString())!!
                .runId,
            history.referenceRunId.toString(),
        )
        assertEquals(
            sample.stageLadders.size + 1,
            account.db
                .stageLadderDao()
                .list(owner)
                .size,
        )
        assertEquals(
            sample.stageLadders.single(),
            account.db
                .stageLadderDao()
                .get(previous.ladderId.toString())!!
                .toDomain(),
        )
    }

    // 모든 열을 비교해 Failure 뒤 일부 저장값만 바뀌는 문제도 잡는다.
    private fun rows(target: TestAccount = account): Map<String, List<List<String?>>> =
        listOf(
            "user_profiles",
            "goal_change_reservations",
            "stage_states",
            "measurement_results",
            "ladder_reservations",
            "stage_ladders",
            "ladder_replacement_history",
            "weekly_run_guides",
            "weekly_run_guide_runs",
            "stage_rule_cursor",
            "runs",
            "outbox",
        ).associateWith { table ->
            target.db.openHelper.readableDatabase.query("SELECT * FROM $table ORDER BY rowid").use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        add((0 until cursor.columnCount).map { if (cursor.isNull(it)) null else cursor.getString(it) })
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
