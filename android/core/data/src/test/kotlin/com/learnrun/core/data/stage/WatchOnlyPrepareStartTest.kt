package com.learnrun.core.data.stage

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.RepositoryFixtures
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.stage.room.StageRuleCursorEntity
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.JourneyEndReason
import com.learnrun.core.domain.model.stage.LadderReplacementReason
import com.learnrun.core.domain.port.StartRequest
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageSelection
import com.learnrun.core.fixtures.SampleBundle
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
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

/**
 * T129: 005가 워치만으로 넘기며 부르는 `prepareStart(mode = WATCH)`도 스테이지 출발과 같이 목표 변경 여정을 한 번만 적용하고
 * 새 여정 기준 snapshot(`journeyId`·`journeyKind` 포함)을 돌려준다(FR-003, FR-042). 휴대폰 run은 만들지 않는다.
 * 시간 고정 30분 늘리기 여정 6단계에서 프로필을 거리 고정 5km로 바꾼 상태로 시작한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WatchOnlyPrepareStartTest {
    private lateinit var account: TestAccount
    private lateinit var repository: StageRepositoryImpl
    private lateinit var sample: SampleBundle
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
    fun `WATCH 출발은 목표 변경 여정을 적용하고 휴대폰 run 없이 새 여정 snapshot을 반환한다`() =
        runTest {
            seed()
            val before = account.journeyRows()
            val input = request()
            val prepared = prepareSuccessfully(input)
            assertApplied(prepared)
            assertEquals(input.runId, prepared.runId)
            assertNull(account.db.runDao().getAggregate(input.runId.toString()))
            val after = account.journeyRows()
            for (table in listOf("user_profiles", "runs", "weekly_run_guides", "weekly_run_guide_runs")) {
                assertEquals(table, before.getValue(table), after.getValue(table))
            }
            assertTrue(account.outbox().isNotEmpty())
            assertTrue(account.outbox().none { it.kind == OutboxKind.RUN })
        }

    @Test
    fun `같은 WATCH draft를 다시 준비해도 여정과 이력과 outbox가 늘지 않는다`() =
        runTest {
            seed()
            val input = request()
            val first = prepareSuccessfully(input)
            assertApplied(first)
            val afterFirst = account.journeyRows()
            clock.advance(Duration.ofMinutes(5))
            assertEquals(first, prepareSuccessfully(input))
            assertEquals(afterFirst, account.journeyRows())
            assertEquals(
                1,
                account.db
                    .stageDao()
                    .observeHistory(owner)
                    .first()
                    .size,
            )
            assertEquals(
                2,
                account.db
                    .journeyDao()
                    .listJourneys(owner)
                    .size,
            )
        }

    @Test
    fun `PHONE과 WATCH는 같은 Room 상태에서 같은 새 여정 snapshot과 저장 결과를 만든다`() =
        runTest {
            assertPhoneWatchEquivalent(RunKind.MAINTENANCE, RunSelection(RunSlotKind.MAINTENANCE))
        }

    @Test
    fun `PHONE과 WATCH 도전은 낮은 단계 선택을 새 여정의 다음 단계 도전으로 정규화한다`() =
        runTest {
            assertPhoneWatchEquivalent(RunKind.CHALLENGE, RunSelection(RunSlotKind.CHALLENGE, StageSelection.Lower(5)))
        }

    @Test
    fun `새 여정 아래로 사라진 낮은 단계 선택은 여정 적용과 월요일 평가까지 모두 롤백한다`() =
        runTest {
            seed()
            clock.advance(Duration.ofDays(7))
            val before = account.journeyRows()
            val input = request().copy(selection = RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(5)))
            assertEquals(DomainResult.Failure(DomainError.Validation("SELECTION_STALE")), repository.prepareStart(input))
            assertEquals(before, account.journeyRows())
            assertNull(account.db.weeklyRunGuideDao().get(owner, week.plusWeeks(1)))
        }

    @Test
    fun `유효하지 않은 snapshot은 여정과 주간 평가를 저장하지 않고 실패한다`() =
        runTest {
            seed()
            clock.advance(Duration.ofDays(7))
            val before = account.journeyRows()
            val input = request().let { it.copy(startSnapshot = it.startSnapshot!!.copy(weightKg = 0.0)) }
            val result = repository.prepareStart(input)
            assertTrue("snapshot 검증 실패가 필요하다: $result", result is DomainResult.Failure)
            assertEquals(before, account.journeyRows())
        }

    @Test
    fun `outbox 저장 실패는 WATCH 여정 적용의 모든 쓰기를 롤백하고 다시 시도하면 한 번 적용한다`() =
        runTest {
            seed()
            clock.advance(Duration.ofDays(7))
            val before = account.journeyRows()
            account.failOn("outbox")
            val input = request()
            assertEquals(DomainResult.Failure(DomainError.Unavailable()), repository.prepareStart(input))
            assertEquals(before, account.journeyRows())
            account.clearFailures("outbox")
            assertApplied(prepareSuccessfully(input))
        }

    @Test
    fun `PHONE과 WATCH 측정 준비는 목표 변경 여정과 모든 저장값을 바꾸지 않는다`() =
        runTest {
            seed()
            val before = account.journeyRows()
            for (mode in listOf(RunMode.PHONE, RunMode.WATCH)) {
                val input =
                    request().copy(
                        mode = mode,
                        phonePosition = if (mode == RunMode.PHONE) PhonePosition.ARMBAND else null,
                        kind = RunKind.ASSESSMENT,
                        selection = null,
                        checkIn = null,
                        goalSnapshot =
                            GoalSnapshot(GoalSnapshotKind.ASSESSMENT, null, null, null, AssessmentConfiguration.COMFORTABLE, 5_400_000),
                    )
                val prepared = prepareSuccessfully(input)
                assertNull(prepared.ladderId)
                assertNull(prepared.journeyId)
                assertNull(prepared.journeyKind)
                assertNull(prepared.currentStageNumber)
                assertNull(prepared.preparedGoalSnapshot)
                assertEquals(before, account.journeyRows())
            }
        }

    private fun request(): StartRequest =
        RepositoryFixtures.maintenanceStart(RunFixtures.runId(169), clock.now()).copy(
            mode = RunMode.WATCH,
            phonePosition = null,
            startedAt = null,
            selection = RunSelection(RunSlotKind.MAINTENANCE),
            preparedPlanVersion = 1,
        )

    private suspend fun prepareSuccessfully(
        input: StartRequest,
        target: StageRepositoryImpl = repository,
    ): RunStartSnapshot {
        val result = target.prepareStart(input)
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
            val before = account.journeyRows()
            assertEquals(before, phoneAccount.journeyRows())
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
            assertEquals(watchSnapshot, prepareSuccessfully(phoneInput, phoneRepository))
            val after = account.journeyRows()
            assertEquals(after, phoneAccount.journeyRows())
            assertNull(account.db.runDao().getAggregate(watchInput.runId.toString()))
            assertNull(phoneAccount.db.runDao().getAggregate(phoneInput.runId.toString()))
            assertEquals(1, account.outbox().size)
            assertEquals(watchSnapshot, prepareSuccessfully(watchInput))
            assertEquals(watchSnapshot, prepareSuccessfully(phoneInput, phoneRepository))
            assertEquals(after, account.journeyRows())
            assertEquals(after, phoneAccount.journeyRows())
        } finally {
            phoneAccount.close()
        }
    }

    private suspend fun seed(target: TestAccount = account) {
        sample = SampleRunGenerator.generate(SampleScenario.STAGE_SECOND_RUN_CHALLENGE_PASS, 69, clock, target.userId)
        target.seedJourneySample(sample)
        target.db.userProfileDao().upsert(
            sample.profile
                .copy(axis = Axis.DISTANCE, goal = Goal(Axis.DISTANCE, distanceMeters = 5_000.0), targetDistanceMeters = null)
                .toEntity(null, null),
        )
        target.db.stageRuleCursorDao().upsert(StageRuleCursorEntity(target.userId.toString(), clock.now(), week, clock.zoneId()))
    }

    private suspend fun assertApplied(
        snapshot: RunStartSnapshot,
        challenge: Boolean = false,
    ) {
        val previous = requireNotNull(sample.stageState)
        val ladder =
            account.db
                .stageLadderDao()
                .get(snapshot.ladderId.toString())!!
                .toDomain()
        assertNotEquals(previous.ladderId, ladder.id)
        assertEquals(LadderSource.GOAL_CHANGE, ladder.source)
        assertEquals(2, ladder.journeyIndex)
        assertEquals(1, ladder.firstStageNumber)
        assertEquals(Axis.DISTANCE, snapshot.axis)
        assertEquals(1, snapshot.currentStageNumber)
        assertEquals(1, snapshot.selectedStageNumber)
        // 001 1.6.0 RunStart 여정은 새 여정을 가리킨다.
        assertEquals(ladder.journeyId, snapshot.journeyId)
        assertEquals(ladder.kind, snapshot.journeyKind)
        assertEquals(ladder.ruleVersion, snapshot.stageRuleVersion)
        val state =
            account.db
                .stageDao()
                .getStage(owner)!!
                .toDomain()
        assertEquals(ladder.id, state.ladderId)
        assertEquals(ladder.journeyId, state.journeyId)
        assertEquals(1, state.currentStageNumber)
        assertEquals(clock.now(), state.reachedAt)
        assertEquals(state.belongingWeek, snapshot.belongingWeek)
        val targetStage = if (challenge) 2 else 1
        val target = requireNotNull(LadderCalculator().stepAt(ladder, targetStage))
        val goal = requireNotNull(snapshot.preparedGoalSnapshot)
        assertEquals(GoalSnapshotKind.STAGE, goal.kind)
        assertEquals(ladder.id, goal.ladderId)
        assertEquals(targetStage, goal.stageNumber)
        assertEquals(target.maintenanceGoal, goal.goal)
        assertEquals(target.paceRange, snapshot.targetPace)
        assertEquals(if (challenge) 2 else null, snapshot.challengeStageNumber)
        val journeys =
            account.db
                .journeyDao()
                .listJourneys(owner)
                .map { it.toDomain() }
        assertEquals(JourneyEndReason.GOAL_CHANGE, journeys.single { it.id == previous.journeyId }.endReason)
        assertNull(journeys.single { it.id == ladder.journeyId }.endedAt)
        val history =
            account.db
                .stageDao()
                .observeHistory(owner)
                .first()
                .single()
                .toDomain()
        assertEquals(LadderReplacementReason.GOAL_CHANGE, history.reason)
        assertEquals(previous.ladderId, history.previousLadderId)
        assertEquals(ladder.id, history.newLadderId)
        assertEquals(previous.currentStageNumber, history.previousLastStageNumber)
        assertEquals(1, history.newStartStageNumber)
        assertEquals(
            sample.stageLadders.single(),
            account.db
                .stageLadderDao()
                .get(previous.ladderId.toString())!!
                .toDomain(),
        )
    }
}
