package com.learnrun.core.data.assessment

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.ProfileRepositoryImpl
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.assessment.PendingAssessment
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.stage.DefaultLadderReplacementRule
import com.learnrun.core.domain.stage.DefaultLadderRules
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.fixtures.assessment.AssessmentFixtures
import com.learnrun.core.fixtures.assessment.AssessmentRunSpec
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Ignore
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
    private val rules = DefaultLadderRules()
    private lateinit var account: TestAccount
    private lateinit var stages: StageRepositoryImpl
    private lateinit var repository: AssessmentRepositoryImpl

    @Before
    fun setUp() {
        account = TestAccount.open()
        runBlocking {
            account.db.userProfileDao().upsert(
                UserProfile.initial(account.userId).copy(axis = Axis.DURATION, weeklyFrequency = 5).toEntity(null, null),
            )
        }
        val outbox = OutboxWriter(ids)
        stages = StageRepositoryImpl(account.databases, outbox, clock, StageRuleEngineImpl(rules))
        val profiles = ProfileRepositoryImpl(account.databases, outbox, clock, ids)
        repository =
            AssessmentRepositoryImpl(account.databases, outbox, clock, ids, stages, profiles, rules, DefaultLadderReplacementRule())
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
    fun `체감 강도 저장 전 바뀐 목표로 제안하고 측정 시작 조건은 보존한다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_12MIN.spec)
            val goal = Goal(Axis.DISTANCE, distanceMeters = 3_000.0)
            account.db.userProfileDao().upsert(
                UserProfile.initial(account.userId).copy(axis = Axis.DISTANCE, goal = goal, weeklyFrequency = 3).toEntity(null, null),
            )

            val proposal = repository.saveValid(run.id, 3).getOrNull()!!

            assertEquals(Axis.DISTANCE, proposal.axis)
            assertEquals(goal, proposal.goal)
            val measurement =
                account.db
                    .stageDao()
                    .getMeasurementByRun(run.id.toString())!!
                    .toDomain()
            assertEquals(Axis.DURATION, measurement.axis)
            assertEquals(720_000L, measurement.sustainedMs)
            assertEquals(run.goalSnapshot.goal, measurement.goal)
        }

    @Test
    fun `기록 목표 거리를 바꿔도 측정 당시 목표와 예상 기록은 보존한다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.RECORD_3KM.spec)
            val goal = Goal(Axis.RECORD, distanceMeters = 3_000.0)
            account.db.userProfileDao().upsert(
                UserProfile
                    .initial(account.userId)
                    .copy(
                        axis = Axis.RECORD,
                        targetDistanceMeters = 3_000.0,
                        goal = goal,
                        weeklyFrequency = 3,
                    ).toEntity(null, null),
            )

            val proposal = repository.saveValid(run.id, 2).getOrNull()!!

            assertEquals(goal, proposal.goal)
            val measured =
                account.db
                    .stageDao()
                    .getMeasurementByRun(run.id.toString())!!
                    .toDomain()
            assertEquals(run.goalSnapshot.goal, measured.goal)
            assertEquals(AssessmentFixtures.RECORD_3KM.expected.estimatedTargetTimeMs, measured.estimatedTargetTimeMs)
        }

    @Test
    fun `제안 후 바뀐 목표와 맞지 않으면 선택을 거절하고 스테이지를 만들지 않는다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_12MIN.spec)
            val proposal = repository.saveValid(run.id, 3).getOrNull()!!
            account.db.userProfileDao().upsert(
                UserProfile.initial(account.userId).copy(axis = Axis.DISTANCE, weeklyFrequency = 3).toEntity(null, null),
            )

            assertEquals(
                DomainResult.Failure(DomainError.Conflict(AssessmentRepositoryImpl.ASSESSMENT_PROPOSAL_STALE)),
                repository.choose(proposal.id, LadderChoice.DEFAULT),
            )
            assertNull(stages.observe().first())
            assertEquals(
                LadderReservationStatus.AWAITING_SELECTION,
                stages
                    .observeReservations()
                    .first()
                    .single()
                    .status,
            )
        }

    @Test
    fun `선택 규칙이 없으면 첫 사다리를 만들지 않는다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_12MIN.spec)
            val proposal = repository.saveValid(run.id, 3).getOrNull()!!
            val outbox = OutboxWriter(ids)
            val withoutRule =
                AssessmentRepositoryImpl(
                    account.databases,
                    outbox,
                    clock,
                    ids,
                    stages,
                    ProfileRepositoryImpl(account.databases, outbox, clock, ids),
                    rules,
                )
            val before = account.outbox()

            assertEquals(DomainResult.Failure(DomainError.Unavailable()), withoutRule.choose(proposal.id, LadderChoice.DEFAULT))
            assertNull(stages.observe().first())
            assertEquals(proposal, stages.observeReservations().first().single())
            assertEquals(before, account.outbox())
        }

    @Test
    fun `프로필이 없으면 예약 값으로 대신 선택하지 않는다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_12MIN.spec)
            val proposal = repository.saveValid(run.id, 3).getOrNull()!!
            account.db.openHelper.writableDatabase
                .execSQL("DELETE FROM user_profiles WHERE user_id = ?", arrayOf(account.userId.toString()))

            assertEquals(
                DomainResult.Failure(DomainError.Validation(ValidationCodes.REQUIRED, "profile")),
                repository.choose(proposal.id, LadderChoice.DEFAULT),
            )
            assertNull(stages.observe().first())
            assertEquals(proposal, stages.observeReservations().first().single())
        }

    @Test
    fun `프로필 축이 없으면 선택을 거절한다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_12MIN.spec)
            val proposal = repository.saveValid(run.id, 3).getOrNull()!!
            account.db.userProfileDao().upsert(UserProfile.initial(account.userId).copy(weeklyFrequency = 3).toEntity(null, null))

            assertEquals(
                DomainResult.Failure(DomainError.Validation(ValidationCodes.REQUIRED, "axis")),
                repository.choose(proposal.id, LadderChoice.DEFAULT),
            )
            assertNull(stages.observe().first())
            assertEquals(proposal, stages.observeReservations().first().single())
        }

    @Test
    fun `기록 목표 거리가 바뀌면 이전 제안을 선택할 수 없다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.RECORD_3KM.spec)
            val profile =
                UserProfile.initial(account.userId).copy(
                    axis = Axis.RECORD,
                    goal = Goal(Axis.RECORD, distanceMeters = 5_000.0),
                    targetDistanceMeters = 5_000.0,
                    weeklyFrequency = 3,
                )
            account.db.userProfileDao().upsert(profile.toEntity(null, null))
            val proposal = repository.saveValid(run.id, 3).getOrNull()!!
            account.db.userProfileDao().upsert(
                profile.copy(goal = Goal(Axis.RECORD, distanceMeters = 3_000.0), targetDistanceMeters = 3_000.0).toEntity(null, null),
            )

            assertEquals(
                DomainResult.Failure(DomainError.Conflict(AssessmentRepositoryImpl.ASSESSMENT_PROPOSAL_STALE)),
                repository.choose(proposal.id, LadderChoice.DEFAULT),
            )
            assertNull(stages.observe().first())
            assertEquals(proposal, stages.observeReservations().first().single())
        }

    @Test
    fun `주간 빈도만 바뀌면 제안을 선택하고 새 빈도로 첫 주를 만든다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_12MIN.spec)
            val proposal = repository.saveValid(run.id, 3).getOrNull()!!
            val profile =
                account.db
                    .userProfileDao()
                    .get(account.userId.toString())!!
                    .toDomain()
            account.db.userProfileDao().upsert(profile.copy(weeklyFrequency = 2).toEntity(null, null))

            assertEquals(DomainResult.Success(Unit), repository.choose(proposal.id, LadderChoice.DEFAULT))
            val stage = stages.observe().first()!!
            assertEquals(
                2,
                account.db
                    .weeklyRunGuideDao()
                    .get(account.userId.toString(), stage.belongingWeek)!!
                    .toDomain()
                    .weeklyFrequency,
            )
        }

    @Test
    fun `첫 사다리 저장 실패는 예약과 스테이지와 outbox를 모두 되돌린다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_12MIN.spec)
            val proposal = repository.saveValid(run.id, 3).getOrNull()!!
            val before = account.outbox()
            account.failOn("stage_ladders")

            assertEquals(DomainResult.Failure(DomainError.Unavailable()), repository.choose(proposal.id, LadderChoice.DEFAULT))
            assertNull(stages.observe().first())
            assertEquals(proposal, stages.observeReservations().first().single())
            assertEquals(before, account.outbox())
            assertNotNull(account.db.stageDao().getMeasurementByRun(run.id.toString()))
        }

    @Test
    fun `현재 프로필이 체중 줄이기면 목표 없는 이어 달리는 시간 사다리를 제안한다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_12MIN.spec)
            val profile =
                UserProfile.initial(account.userId).copy(
                    axis = Axis.WEIGHT,
                    goal = Goal(Axis.WEIGHT, targetWeightKg = 63.0, periodWeeks = 8),
                    currentWeightKg = 70.0,
                    weeklyFrequency = 3,
                )
            account.db.userProfileDao().upsert(profile.toEntity(null, null))

            val proposal = repository.saveValid(run.id, 3).getOrNull()!!

            assertEquals(Axis.DURATION, proposal.axis)
            assertNull(proposal.goal)
            assertEquals(LadderReservationStatus.AWAITING_SELECTION, proposal.status)
            assertNotNull(account.db.stageDao().getMeasurementByRun(run.id.toString()))
            assertEquals(listOf(proposal), stages.observeReservations().first())

            assertEquals(DomainResult.Success(Unit), repository.choose(proposal.id, LadderChoice.DEFAULT))
            assertEquals(Axis.DURATION, stages.observe().first()!!.axis)
        }

    @Test
    fun `saveValid는 측정 결과와 대기 제안을 한 변경으로 저장한다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_12MIN.spec)
            val outboxBefore = account.outbox().size

            val reservation = repository.saveValid(run.id, perceivedExertion = 3).getOrNull()!!

            val measurement = account.db.stageDao().getMeasurementByRun(run.id.toString())
            assertNotNull(measurement)
            assertEquals(3, measurement!!.perceivedExertion)
            assertEquals(MeasurementType.FIRST, measurement.type)
            assertEquals(720_000L, measurement.sustainedMs)
            assertEquals(LadderReservationStatus.AWAITING_SELECTION, reservation.status)
            assertEquals(ReservationBoundary.INITIAL_SELECTION, reservation.boundary)
            assertEquals(measurement.id, reservation.measurementId.toString())
            // 12분 × 0.8 = 9분 36초 → 9분
            assertEquals(Goal(Axis.DURATION, durationMs = 540_000), reservation.recommendedFirstGoal)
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
                AssessmentFixtures.RECORD_3KM.expected.estimatedTargetTimeMs,
                account.db
                    .stageDao()
                    .getMeasurementByRun(run.id.toString())!!
                    .estimatedTargetTimeMs,
            )
        }

    @Test
    fun `첫 측정에서 기본으로 시작을 고르면 1단계 StageState와 APPLIED 예약을 함께 저장한다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_12MIN.spec)
            val reservation = repository.saveValid(run.id, perceivedExertion = 3).getOrNull()!!

            val result = repository.choose(reservation.id, LadderChoice.DEFAULT)

            assertEquals(DomainResult.Success(Unit), result)
            val stage = stages.observe().first()!!
            assertEquals(1, stage.currentStageNumber)
            assertEquals(Goal(Axis.DURATION, durationMs = 540_000), stage.maintenanceGoal)
            assertEquals(reservation.recommendedPace, stage.targetPace)
            assertEquals(reservation.measurementId, stage.assessmentId)
            val applied = stages.observeReservations().first().single()
            assertEquals(LadderReservationStatus.APPLIED, applied.status)
            assertEquals(LadderChoice.DEFAULT, applied.choice)
            assertEquals(1, applied.startStageNumber)
            val ladder =
                account.db
                    .stageLadderDao()
                    .get(stage.ladderId.toString())!!
                    .toDomain()
            val guide =
                account.db
                    .weeklyRunGuideDao()
                    .get(account.userId.toString(), stage.belongingWeek)!!
                    .toDomain()
            assertEquals(stage.maintenanceGoal, ladder.firstStageGoal)
            // stage-2.0.0 여정의 도전 목표는 고정 폭 nextStageGoal이 아니라 같은 여정 사다리의 2단계 목표다.
            assertTrue(ladder.isJourney)
            assertEquals(stage.challengeGoal, LadderCalculator().stepAt(ladder, 2)!!.maintenanceGoal)
            assertEquals(5, guide.weeklyFrequency)
            assertEquals(0, guide.completedRuns)
        }

    @Test
    @Ignore("[1.6.0-보류] 첫 측정 EASIER 거절(001 T222). 003 T098·T099에서 조금 쉽게를 지울 때 함께 정리")
    fun `첫 측정에서 조금 쉽게를 고르면 한 칸 더 쉬운 목표로 시작한다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_12MIN.spec)
            val reservation = repository.saveValid(run.id, perceivedExertion = 3).getOrNull()!!

            repository.choose(reservation.id, LadderChoice.EASIER)

            val stage = stages.observe().first()!!
            assertEquals(Goal(Axis.DURATION, durationMs = 420_000), stage.maintenanceGoal)
            assertEquals(
                stage.maintenanceGoal,
                account.db
                    .stageLadderDao()
                    .get(stage.ladderId.toString())!!
                    .toDomain()
                    .firstStageGoal,
            )
        }

    @Test
    fun `첫 측정 선택에서 지금 스테이지 유지는 고를 수 없다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_12MIN.spec)
            val reservation = repository.saveValid(run.id, perceivedExertion = 3).getOrNull()!!

            val result = repository.choose(reservation.id, LadderChoice.KEEP)

            assertTrue(result is DomainResult.Failure)
            assertNull(stages.observe().first())
        }

    @Test
    fun `결과가 없는 종료된 측정 run은 체감 강도 대기로 돌아오고 고르면 사라진다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_12MIN.spec)

            assertEquals(PendingAssessment.AwaitingResult(run.id), repository.observePending().first())
            val outcome = repository.evaluate(run.id).getOrNull()!!
            assertEquals(720_000L, outcome.computation.sustainedMs)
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
            val firstRun = insertRun(AssessmentFixtures.USER_12MIN.spec, seed = 1)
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
            val run = insertRun(AssessmentFixtures.USER_12MIN.spec)
            val first = repository.saveValid(run.id, perceivedExertion = 3).getOrNull()!!

            val again = repository.saveValid(run.id, perceivedExertion = 3)

            assertEquals(DomainResult.Success(first), again)
            assertEquals(1, stages.observeReservations().first().size)
        }

    @Test
    fun `004 규칙이 없으면 추천이 필요한 저장은 Unavailable이다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_12MIN.spec)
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
            val run = insertRun(AssessmentFixtures.USER_12MIN.spec.copy(axis = Axis.WEIGHT, goal = goal))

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
            val run = insertRun(AssessmentFixtures.USER_12MIN.spec)
            repository.saveValid(run.id, perceivedExertion = 3)

            val history = repository.observeHistory().first()

            assertEquals(listOf(run.id), history.map { it.runId })
        }
}
