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
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.stage.DefaultJourneyRules
import com.learnrun.core.domain.stage.JourneyGoalUnreachableException
import com.learnrun.core.domain.stage.JourneyPreview
import com.learnrun.core.domain.stage.JourneyRules
import com.learnrun.core.domain.stage.ProfileStageTarget
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.fixtures.assessment.AssessmentFixtures
import com.learnrun.core.fixtures.assessment.AssessmentRunSpec
import com.learnrun.core.fixtures.assessment.Leg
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
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

// T034·T094·T123: 유효 측정 저장과 첫 여정 "시작"의 StageState·여정 생성, 체감 강도 대기 복구(research R9·R11, FR-015·024).
// 첫 여정 계산은 004 실제 규칙(DefaultJourneyRules)을 쓴다. 수치 golden은 004 JourneyRulesTest가 맡는다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AssessmentRepositoryFirstTest {
    private val clock = FixedClock(Instant.parse("2026-10-20T03:00:00Z"), RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(34)
    private lateinit var account: TestAccount
    private lateinit var stages: StageRepositoryImpl
    private lateinit var repository: AssessmentRepositoryImpl

    @Before
    fun setUp() {
        account = TestAccount.open()
        runBlocking { saveProfile(Axis.DURATION, Goal(Axis.DURATION, durationMs = 30 * MIN), weeklyFrequency = 5) }
        val outbox = OutboxWriter(ids)
        stages = StageRepositoryImpl(account.databases, outbox, clock, StageRuleEngineImpl())
        repository =
            AssessmentRepositoryImpl(
                account.databases,
                outbox,
                ids,
                stages,
                DefaultJourneyRules(),
                profiles = ProfileRepositoryImpl(account.databases, outbox, clock, ids),
            )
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

    private suspend fun saveProfile(
        axis: Axis?,
        goal: Goal?,
        targetDistanceMeters: Double? = null,
        weeklyFrequency: Int = 3,
    ) {
        account.db.userProfileDao().upsert(
            UserProfile
                .initial(account.userId)
                .copy(axis = axis, goal = goal, targetDistanceMeters = targetDistanceMeters, weeklyFrequency = weeklyFrequency)
                .toEntity(null, null),
        )
    }

    @Test
    fun `saveValid는 측정 결과와 첫 여정 제안을 한 변경으로 저장한다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_12MIN.spec)
            val outboxBefore = account.outbox().size

            val reservation = repository.saveValid(run.id, perceivedExertion = 3).getOrNull()!!

            val measurement = account.db.stageDao().getMeasurementByRun(run.id.toString())
            assertNotNull(measurement)
            assertEquals(3, measurement!!.perceivedExertion)
            assertEquals(720_000L, measurement.sustainedMs)
            assertEquals(LadderReservationStatus.AWAITING_SELECTION, reservation.status)
            assertEquals(ReservationBoundary.INITIAL_SELECTION, reservation.boundary)
            assertEquals(JourneyKind.EXTEND, reservation.journeyKind)
            assertEquals(Axis.DURATION, reservation.axis)
            assertEquals(Goal(Axis.DURATION, durationMs = 30 * MIN), reservation.goal)
            assertEquals(measurement.id, reservation.measurementId.toString())
            val outbox = account.outbox().drop(outboxBefore)
            assertEquals(listOf(OutboxKind.FOUNDATION), outbox.map { it.kind })
            assertTrue(outbox.single().payload.contains(measurement.id))
            assertTrue(outbox.single().payload.contains(reservation.id.toString()))
        }

    @Test
    fun `체감 강도와 관계없이 같은 측정값이면 같은 첫 여정을 제안한다`() =
        runTest {
            val easy = repository.saveValid(insertRun(AssessmentFixtures.USER_12MIN.spec, seed = 1).id, perceivedExertion = 1).getOrNull()!!
            val hard = repository.saveValid(insertRun(AssessmentFixtures.USER_12MIN.spec, seed = 2).id, perceivedExertion = 5).getOrNull()!!

            assertEquals(easy.journeyKind, hard.journeyKind)
            assertEquals(easy.recommendedFirstGoal, hard.recommendedFirstGoal)
            assertEquals(easy.recommendedPace, hard.recommendedPace)
            assertEquals(easy.reason, hard.reason)
        }

    @Test
    fun `시작하면 1단계 StageState·여정·APPLIED 추천 기록을 함께 저장한다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_12MIN.spec)
            val reservation = repository.saveValid(run.id, perceivedExertion = 3).getOrNull()!!

            assertEquals(DomainResult.Success(Unit), repository.start(reservation.id))

            val stage = stages.observe().first()!!
            assertEquals(1, stage.currentStageNumber)
            assertEquals(reservation.recommendedFirstGoal, stage.maintenanceGoal)
            assertEquals(reservation.measurementId, stage.assessmentId)
            val applied = stages.observeReservations().first().single()
            assertEquals(LadderReservationStatus.APPLIED, applied.status)
            assertEquals(LadderChoice.DEFAULT, applied.choice)
            assertEquals(reservation.recommendedFirstGoal, applied.selectedFirstGoal)
            assertEquals(1, applied.startStageNumber)
            val ladder =
                account.db
                    .stageLadderDao()
                    .get(stage.ladderId.toString())!!
                    .toDomain()
            assertTrue(ladder.isJourney)
            assertEquals(JourneyKind.EXTEND, ladder.kind)
            val guide =
                account.db
                    .weeklyRunGuideDao()
                    .get(account.userId.toString(), stage.belongingWeek)!!
                    .toDomain()
            assertEquals(5, guide.weeklyFrequency)
        }

    @Test
    fun `중간 목표를 고르고 시작하면 그 값이 여정 목표가 된다`() =
        runTest {
            // 1.1km를 10분에 달려 버티기 990m로 시작하고, 30단계로 42.195km에 못 닿아 중간 목표 2·3·5km를 고를 수 있다.
            val run = insertRun(AssessmentRunSpec(legs = listOf(Leg.Move(10 * MIN, 600_000.0 / 1_100))))
            saveProfile(Axis.DISTANCE, Goal(Axis.DISTANCE, distanceMeters = 42_195.0))
            val reservation = repository.saveValid(run.id, perceivedExertion = 3).getOrNull()!!
            val recommendation = repository.observeProposal(reservation.id).first()!!.recommendation!!
            assertEquals(JourneyKind.HOLD, recommendation.kind)
            assertTrue(recommendation.intermediateOptions.size > 1)
            assertEquals(recommendation.intermediateOptions.last(), recommendation.defaultIntermediate)
            val chosen = recommendation.intermediateOptions.first()

            assertEquals(DomainResult.Success(Unit), repository.start(reservation.id, chosen))

            val stage = stages.observe().first()!!
            val ladder =
                account.db
                    .stageLadderDao()
                    .get(stage.ladderId.toString())!!
                    .toDomain()
            assertEquals(chosen, ladder.journeyGoal)
            assertEquals(true, ladder.intermediateGoal)
        }

    @Test
    fun `직접 입력 범위 밖이거나 단위에 맞지 않는 중간 목표, 후보가 없는 여정의 중간 목표는 거절한다`() =
        runTest {
            val withOptions = insertRun(AssessmentRunSpec(legs = listOf(Leg.Move(10 * MIN, 600_000.0 / 1_100))), seed = 1)
            saveProfile(Axis.DISTANCE, Goal(Axis.DISTANCE, distanceMeters = 42_195.0))
            val reservation = repository.saveValid(withOptions.id, perceivedExertion = 3).getOrNull()!!
            // 2026-11-09부터 범위 안이고 단위에 맞으면 후보에 없어도 받는다(003 FR-024). 범위 밖·단위 어긋남만 거절한다.
            val outOfRange = Goal(Axis.DISTANCE, distanceMeters = 40_000.0)
            val offUnit = Goal(Axis.DISTANCE, distanceMeters = 2_050.0)

            for (goal in listOf(outOfRange, offUnit)) {
                assertEquals(
                    DomainResult.Failure(DomainError.Validation(ValidationCodes.NOT_ALLOWED, "journeyGoal")),
                    repository.start(reservation.id, goal),
                )
            }
            assertNull(stages.observe().first())

            saveProfile(Axis.DURATION, Goal(Axis.DURATION, durationMs = 30 * MIN))
            val plain = repository.saveValid(insertRun(AssessmentFixtures.USER_12MIN.spec, seed = 2).id, 3).getOrNull()!!
            assertEquals(
                DomainResult.Failure(DomainError.Validation(ValidationCodes.NOT_ALLOWED, "journeyGoal")),
                repository.start(plain.id, Goal(Axis.DURATION, durationMs = 20 * MIN)),
            )
        }

    @Test
    fun `측정 run이 없으면 재계산 없이 추천 기록대로 시작한다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_12MIN.spec)
            val reservation = repository.saveValid(run.id, perceivedExertion = 3).getOrNull()!!
            account.db.runDao().deleteRun(run.id.toString())

            assertEquals(DomainResult.Success(Unit), repository.start(reservation.id))
            assertEquals(reservation.recommendedFirstGoal, stages.observe().first()!!.maintenanceGoal)
        }

    @Test
    fun `측정 run이 없어도 축이 바뀌었으면 오래된 제안으로 거절한다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_12MIN.spec)
            val reservation = repository.saveValid(run.id, perceivedExertion = 3).getOrNull()!!
            account.db.runDao().deleteRun(run.id.toString())
            saveProfile(Axis.DISTANCE, Goal(Axis.DISTANCE, distanceMeters = 5_000.0))

            assertEquals(
                DomainResult.Failure(DomainError.Conflict(AssessmentRepositoryImpl.ASSESSMENT_PROPOSAL_STALE)),
                repository.start(reservation.id),
            )
            assertNull(stages.observe().first())
        }

    @Test
    fun `첫 측정 제안은 지금 여정 계속으로 닫지 않는다`() =
        runTest {
            val reservation = repository.saveValid(insertRun(AssessmentFixtures.USER_12MIN.spec).id, perceivedExertion = 3).getOrNull()!!

            assertEquals(
                DomainResult.Failure(DomainError.Validation(ValidationCodes.NOT_ALLOWED, "measurement.type")),
                repository.dismiss(reservation.id),
            )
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
    fun `004가 여정을 풀지 못하면 측정만 남기고 제안 없이 실패를 돌려준다`() =
        runTest {
            // 004가 중간 목표로도 30단계 안에 닿는 여정을 풀지 못하는 경우를 규칙 대역으로 만든다.
            val unsolvable =
                object : JourneyRules by DefaultJourneyRules() {
                    override fun firstJourney(
                        measurement: MeasurementResult,
                        target: ProfileStageTarget,
                    ): JourneyPreview = throw JourneyGoalUnreachableException("unreachable")
                }
            val repository =
                AssessmentRepositoryImpl(
                    account.databases,
                    OutboxWriter(ids),
                    ids,
                    stages,
                    unsolvable,
                    profiles = ProfileRepositoryImpl(account.databases, OutboxWriter(ids), clock, ids),
                )
            val run = insertRun(AssessmentFixtures.USER_12MIN.spec)
            val unavailable = DomainResult.Failure(AssessmentRepositoryImpl.JOURNEY_UNAVAILABLE)

            assertEquals(unavailable, repository.saveValid(run.id, perceivedExertion = 3))
            // 측정은 남겨 앱을 다시 열어도 같은 결과 화면에 갇히지 않고, 다시 눌러도 같은 안내다.
            assertNotNull(account.db.stageDao().getMeasurementByRun(run.id.toString()))
            assertEquals(emptyList<Any>(), stages.observeReservations().first())
            assertNull(repository.observePending().first())
            assertEquals(unavailable, repository.saveValid(run.id, perceivedExertion = 3))
        }

    @Test
    fun `체감 강도 저장 전 바뀐 목표로 제안하고 측정 시작 조건은 보존한다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_12MIN.spec)
            val goal = Goal(Axis.DISTANCE, distanceMeters = 3_000.0)
            saveProfile(Axis.DISTANCE, goal)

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
    fun `기록 줄이기 프로필은 거리 고정 여정으로 제안하고 측정 당시 예상 기록은 보존한다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.RECORD_3KM.spec)
            saveProfile(Axis.RECORD, Goal(Axis.RECORD, distanceMeters = 3_000.0), targetDistanceMeters = 3_000.0)

            val proposal = repository.saveValid(run.id, 2).getOrNull()!!

            assertEquals(Axis.DISTANCE, proposal.axis)
            assertEquals(Goal(Axis.DISTANCE, distanceMeters = 3_000.0), proposal.goal)
            val measured =
                account.db
                    .stageDao()
                    .getMeasurementByRun(run.id.toString())!!
                    .toDomain()
            assertEquals(run.goalSnapshot.goal, measured.goal)
            assertEquals(AssessmentFixtures.RECORD_3KM.expected.estimatedTargetTimeMs, measured.estimatedTargetTimeMs)
        }

    @Test
    fun `제안 뒤 고정값이 바뀌면 시작을 거절하고 스테이지를 만들지 않는다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_12MIN.spec)
            val proposal = repository.saveValid(run.id, 3).getOrNull()!!
            saveProfile(Axis.DURATION, Goal(Axis.DURATION, durationMs = 40 * MIN), weeklyFrequency = 5)

            assertEquals(
                DomainResult.Failure(DomainError.Conflict(AssessmentRepositoryImpl.ASSESSMENT_PROPOSAL_STALE)),
                repository.start(proposal.id),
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
    fun `프로필 축이 없으면 추천 기록 값으로 대신 시작하지 않는다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_12MIN.spec)
            val proposal = repository.saveValid(run.id, 3).getOrNull()!!
            saveProfile(axis = null, goal = null)

            assertEquals(
                DomainResult.Failure(DomainError.Validation(ValidationCodes.REQUIRED, "axis")),
                repository.start(proposal.id),
            )
            assertNull(stages.observe().first())
        }

    @Test
    fun `주간 빈도만 바뀌면 제안대로 시작하고 새 빈도로 첫 주를 만든다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_12MIN.spec)
            val proposal = repository.saveValid(run.id, 3).getOrNull()!!
            saveProfile(Axis.DURATION, Goal(Axis.DURATION, durationMs = 30 * MIN), weeklyFrequency = 2)

            assertEquals(DomainResult.Success(Unit), repository.start(proposal.id))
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
    fun `첫 여정 저장 실패는 추천 기록과 스테이지와 outbox를 모두 되돌린다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_12MIN.spec)
            val proposal = repository.saveValid(run.id, 3).getOrNull()!!
            val before = account.outbox()
            account.failOn("stage_ladders")

            assertEquals(DomainResult.Failure(DomainError.Unavailable()), repository.start(proposal.id))
            assertNull(stages.observe().first())
            assertEquals(proposal, stages.observeReservations().first().single())
            assertEquals(before, account.outbox())
            assertNotNull(account.db.stageDao().getMeasurementByRun(run.id.toString()))
        }

    @Test
    fun `현재 프로필이 체중 줄이기면 목표 없는 시간 고정 30분 여정을 제안한다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_12MIN.spec)
            saveProfile(Axis.WEIGHT, Goal(Axis.WEIGHT, targetWeightKg = 63.0, periodWeeks = 8))

            val proposal = repository.saveValid(run.id, 3).getOrNull()!!

            assertEquals(Axis.DURATION, proposal.axis)
            assertEquals(Goal(Axis.DURATION, durationMs = 30 * MIN), proposal.goal)
            assertEquals(DomainResult.Success(Unit), repository.start(proposal.id))
            assertEquals(Axis.DURATION, stages.observe().first()!!.axis)
        }

    @Test
    fun `결과가 없는 종료된 측정 run은 체감 강도 대기로 돌아오고 시작하면 사라진다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_12MIN.spec)

            assertEquals(PendingAssessment.AwaitingResult(run.id), repository.observePending().first())
            val outcome = repository.evaluate(run.id).getOrNull()!!
            assertEquals(720_000L, outcome.computation.sustainedMs)
            assertNull(outcome.saved)

            val reservation = repository.saveValid(run.id, perceivedExertion = 3).getOrNull()!!
            assertEquals(PendingAssessment.AwaitingSelection(reservation), repository.observePending().first())

            repository.start(reservation.id)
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
            val first = repository.saveValid(insertRun(AssessmentFixtures.USER_12MIN.spec, seed = 1).id, 3).getOrNull()!!

            val second = repository.saveValid(insertRun(AssessmentFixtures.SHORT_STOP_10S.spec, seed = 2).id, 3).getOrNull()!!

            val byId = stages.observeReservations().first().associateBy { it.id }
            assertEquals(LadderReservationStatus.CANCELLED, byId.getValue(first.id).status)
            assertEquals(LadderReservationStatus.AWAITING_SELECTION, byId.getValue(second.id).status)
        }

    @Test
    fun `같은 run으로 saveValid를 다시 부르면 처음 만든 제안을 돌려준다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_12MIN.spec)
            val first = repository.saveValid(run.id, perceivedExertion = 3).getOrNull()!!

            assertEquals(DomainResult.Success(first), repository.saveValid(run.id, perceivedExertion = 3))
            assertEquals(1, stages.observeReservations().first().size)
        }

    @Test
    fun `이전 체중 목표 측정 run은 남기고 여정 추천과 재개는 막는다`() =
        runTest {
            val goal = Goal(Axis.WEIGHT, targetWeightKg = 63.0)
            val run = insertRun(AssessmentFixtures.USER_12MIN.spec.copy(axis = Axis.WEIGHT, goal = goal))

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

            assertEquals(listOf(run.id), repository.observeHistory().first().map { it.runId })
        }

    private companion object {
        const val MIN = 60_000L
    }
}
