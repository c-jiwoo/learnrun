package com.learnrun.core.data.assessment

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.repository.ProfileRepositoryImpl
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.assessment.LadderRecommender
import com.learnrun.core.domain.assessment.PendingAssessment
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.port.InitialLadder
import com.learnrun.core.domain.port.StageRuleEngine
import com.learnrun.core.domain.stage.LadderRules
import com.learnrun.core.fixtures.assessment.AssessmentFixtures
import com.learnrun.core.fixtures.assessment.AssessmentRunSpec
import com.learnrun.core.fixtures.assessment.FakeLadderRules
import com.learnrun.core.fixtures.fake.FakeStageRuleEngine
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

// T034: 유효 측정 저장, 첫 측정 선택의 StageState 생성, 체감 강도 대기 복구(research R9·R11)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AssessmentRepositoryFirstTest {
    private val clock = FixedClock(Instant.parse("2026-10-20T03:00:00Z"), RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(34)
    private val rules = FakeLadderRules()
    private lateinit var account: TestAccount
    private lateinit var stages: StageRepositoryImpl
    private lateinit var repository: AssessmentRepositoryImpl

    @Before
    fun setUp() {
        account = TestAccount.open()
        val outbox = OutboxWriter(ids)
        stages = StageRepositoryImpl(account.databases, outbox, clock, EasierAwareRuleEngine(SeededIdGenerator(7), rules))
        val profiles = ProfileRepositoryImpl(account.databases, outbox, clock, ids)
        repository = AssessmentRepositoryImpl(account.databases, outbox, clock, ids, stages, profiles, rules)
    }

    @After
    fun tearDown() = account.close()

    private suspend fun insertRun(
        spec: AssessmentRunSpec,
        seed: Long = 1,
    ): RunRecord {
        val run = AssessmentFixtures.run(spec, seed, clock, account.userId)
        account.db.runDao().upsertAggregate(run.toAggregate())
        return run
    }

    @Test
    fun `saveValid는 측정 결과와 대기 제안을 한 변경으로 저장한다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_8MIN.spec)
            val outboxBefore = account.outbox().size

            val reservation = repository.saveValid(run.id, perceivedExertion = 3).getOrNull()!!

            val measurement = account.db.stageDao().getMeasurementByRun(run.id.toString())
            assertNotNull(measurement)
            assertEquals(3, measurement!!.perceivedExertion)
            assertEquals(MeasurementType.FIRST, measurement.type)
            assertEquals(480_000L, measurement.sustainedMs)
            assertEquals(LadderReservationStatus.AWAITING_SELECTION, reservation.status)
            assertEquals(ReservationBoundary.INITIAL_SELECTION, reservation.boundary)
            assertEquals(measurement.id, reservation.measurementId.toString())
            // 8분 × 0.8 = 6분 24초 → 6분
            assertEquals(Goal(Axis.DURATION, durationMs = 360_000), reservation.recommendedFirstGoal)
            val outbox = account.outbox().drop(outboxBefore)
            assertEquals(listOf(OutboxKind.FOUNDATION), outbox.map { it.kind })
            assertTrue(outbox.single().payload.contains(measurement.id))
            assertTrue(outbox.single().payload.contains(reservation.id.toString()))
        }

    @Test
    fun `기록 줄이기 측정은 예상 기록을 함께 저장한다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.RECORD_3KM.spec)

            repository.saveValid(run.id, perceivedExertion = 2)

            assertEquals(
                1_800_000L,
                account.db
                    .stageDao()
                    .getMeasurementByRun(run.id.toString())!!
                    .estimatedTargetTimeMs,
            )
        }

    @Test
    fun `첫 측정에서 기본으로 시작을 고르면 1단계 StageState와 APPLIED 예약을 함께 저장한다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_8MIN.spec)
            val reservation = repository.saveValid(run.id, perceivedExertion = 3).getOrNull()!!

            val result = repository.choose(reservation.id, LadderChoice.DEFAULT)

            assertEquals(DomainResult.Success(Unit), result)
            val stage = stages.observe().first()!!
            assertEquals(1, stage.currentStageNumber)
            assertEquals(Goal(Axis.DURATION, durationMs = 360_000), stage.maintenanceGoal)
            assertEquals(reservation.recommendedPace, stage.targetPace)
            assertEquals(reservation.measurementId, stage.assessmentId)
            val applied = stages.observeReservations().first().single()
            assertEquals(LadderReservationStatus.APPLIED, applied.status)
            assertEquals(LadderChoice.DEFAULT, applied.choice)
            assertEquals(1, applied.startStageNumber)
        }

    @Test
    fun `첫 측정에서 조금 쉽게를 고르면 한 칸 더 쉬운 목표로 시작한다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_8MIN.spec)
            val reservation = repository.saveValid(run.id, perceivedExertion = 3).getOrNull()!!

            repository.choose(reservation.id, LadderChoice.EASIER)

            assertEquals(Goal(Axis.DURATION, durationMs = 240_000), stages.observe().first()!!.maintenanceGoal)
        }

    @Test
    fun `첫 측정 선택에서 지금 스테이지 유지는 고를 수 없다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_8MIN.spec)
            val reservation = repository.saveValid(run.id, perceivedExertion = 3).getOrNull()!!

            val result = repository.choose(reservation.id, LadderChoice.KEEP)

            assertTrue(result is DomainResult.Failure)
            assertNull(stages.observe().first())
        }

    @Test
    fun `결과가 없는 종료된 측정 run은 체감 강도 대기로 돌아오고 고르면 사라진다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_8MIN.spec)

            assertEquals(PendingAssessment.AwaitingResult(run.id), repository.observePending().first())
            val outcome = repository.evaluate(run.id).getOrNull()!!
            assertEquals(480_000L, outcome.computation.sustainedMs)
            assertNull(outcome.saved)

            val reservation = repository.saveValid(run.id, perceivedExertion = 3).getOrNull()!!
            assertEquals(PendingAssessment.AwaitingSelection(reservation), repository.observePending().first())
            assertEquals(
                reservation.measurementId,
                repository
                    .evaluate(run.id)
                    .getOrNull()!!
                    .saved
                    ?.id,
            )

            repository.choose(reservation.id, LadderChoice.DEFAULT)
            assertNull(repository.observePending().first())
        }

    @Test
    fun `앱을 다시 열어 계산해도 같은 측정값이다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.SHORT_STOP_10S.spec)

            val first = repository.evaluate(run.id).getOrNull()!!.computation
            val again = repository.evaluate(run.id).getOrNull()!!.computation

            assertEquals(AssessmentFixtures.SHORT_STOP_10S.expected, first)
            assertEquals(first, again)
        }

    @Test
    fun `새 유효 측정이 생기면 이전 대기 제안을 취소한다`() =
        runTest {
            val firstRun = insertRun(AssessmentFixtures.USER_8MIN.spec, seed = 1)
            val secondRun = insertRun(AssessmentFixtures.SHORT_STOP_10S.spec, seed = 2)
            val first = repository.saveValid(firstRun.id, perceivedExertion = 3).getOrNull()!!

            val second = repository.saveValid(secondRun.id, perceivedExertion = 3).getOrNull()!!

            val byId = stages.observeReservations().first().associateBy { it.id }
            assertEquals(LadderReservationStatus.CANCELLED, byId.getValue(first.id).status)
            assertEquals(LadderReservationStatus.AWAITING_SELECTION, byId.getValue(second.id).status)
        }

    @Test
    fun `같은 run으로 saveValid를 다시 부르면 처음 만든 제안을 돌려준다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_8MIN.spec)
            val first = repository.saveValid(run.id, perceivedExertion = 3).getOrNull()!!

            val again = repository.saveValid(run.id, perceivedExertion = 3)

            assertEquals(DomainResult.Success(first), again)
            assertEquals(1, stages.observeReservations().first().size)
        }

    @Test
    fun `004 규칙이 없으면 추천이 필요한 저장은 Unavailable이다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_8MIN.spec)
            val outbox = OutboxWriter(ids)
            val withoutRules =
                AssessmentRepositoryImpl(
                    account.databases,
                    outbox,
                    clock,
                    ids,
                    stages,
                    ProfileRepositoryImpl(account.databases, outbox, clock, ids),
                    null,
                )

            assertEquals(DomainResult.Failure(DomainError.Unavailable()), withoutRules.saveValid(run.id, perceivedExertion = 3))
            assertNull(account.db.stageDao().getMeasurementByRun(run.id.toString()))
        }

    @Test
    fun `이전 체중 목표 측정 run은 남기고 사다리 추천과 재개는 막는다`() =
        runTest {
            val goal = Goal(Axis.WEIGHT, targetWeightKg = 63.0)
            val run = insertRun(AssessmentFixtures.USER_8MIN.spec.copy(axis = Axis.WEIGHT, goal = goal))

            val storedRun =
                account.db
                    .runDao()
                    .getAggregate(run.id.toString())!!
                    .toDomain()
            assertEquals(goal, storedRun.goalSnapshot.goal)
            assertEquals(
                DomainResult.Failure(DomainError.Validation(ValidationCodes.NOT_ALLOWED, "axis")),
                repository.saveValid(run.id, perceivedExertion = 3),
            )
            assertNull(account.db.stageDao().getMeasurementByRun(run.id.toString()))
            assertNull(repository.observePending().first())
        }

    @Test
    fun `측정 이력은 저장한 결과를 최근 순으로 준다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_8MIN.spec)
            repository.saveValid(run.id, perceivedExertion = 3)

            val history = repository.observeHistory().first()

            assertEquals(listOf(run.id), history.map { it.runId })
        }
}

/**
 * 004 첫 사다리 규칙 대역. "조금 쉽게"를 고르면 003 [LadderRecommender.easier]로 한 칸 더 쉬운 목표를 쓴다.
 * 004 `createInitialLadder` 구현이 이렇게 003 규칙을 불러야 FR-014가 지켜진다(tasks.md 협의 사항).
 */
private class EasierAwareRuleEngine(
    ids: IdGenerator,
    private val rules: LadderRules,
    private val delegate: StageRuleEngine = FakeStageRuleEngine(ids),
) : StageRuleEngine by delegate {
    override fun createInitialLadder(
        reservation: LadderReservation,
        choice: LadderChoice,
        clock: Clock,
    ): InitialLadder {
        val base = delegate.createInitialLadder(reservation, choice, clock)
        if (choice != LadderChoice.EASIER) return base
        val target = reservation.goal?.distanceMeters
        val easier = LadderRecommender.easier(reservation.recommendedFirstGoal, reservation.axis, target, rules)
        return base.copy(firstStageGoal = easier, challengeGoal = rules.nextStageGoal(reservation.axis, easier, target))
    }
}
