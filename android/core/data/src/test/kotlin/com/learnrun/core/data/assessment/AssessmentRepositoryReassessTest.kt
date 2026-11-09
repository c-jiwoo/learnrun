package com.learnrun.core.data.assessment

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.ProfileRepositoryImpl
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.stage.DefaultLadderReplacementRule
import com.learnrun.core.fixtures.assessment.AssessmentFixtures
import com.learnrun.core.fixtures.assessment.AssessmentRunSpec
import com.learnrun.core.fixtures.assessment.FakeLadderRules
import com.learnrun.core.fixtures.fake.FakeStageRuleEngine
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

// T048: 무효 측정 저장, 재측정 선택(RESERVED·KEPT), 취소된 예약 다시 제안(research R9·R11, US3 AS1·AS4~AS8)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AssessmentRepositoryReassessTest {
    private val clock = FixedClock(Instant.parse("2026-10-20T03:00:00Z"), RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(48)
    private lateinit var account: TestAccount
    private lateinit var stages: StageRepositoryImpl
    private lateinit var profiles: ProfileRepositoryImpl
    private lateinit var repository: AssessmentRepositoryImpl

    @Before
    fun setUp() {
        account = TestAccount.open()
        runBlocking {
            account.db.userProfileDao().upsert(
                UserProfile.initial(account.userId).copy(axis = Axis.DURATION, weeklyFrequency = 3).toEntity(null, null),
            )
        }
        val outbox = OutboxWriter(ids)
        stages = StageRepositoryImpl(account.databases, outbox, clock, FakeStageRuleEngine(SeededIdGenerator(7)))
        profiles = ProfileRepositoryImpl(account.databases, outbox, clock, ids)
        repository =
            AssessmentRepositoryImpl(
                account.databases,
                outbox,
                clock,
                ids,
                stages,
                profiles,
                FakeLadderRules(),
                DefaultLadderReplacementRule(),
            )
    }

    @After
    fun tearDown() = account.close()

    private suspend fun insertRun(
        spec: AssessmentRunSpec,
        seed: Long,
    ): RunRecord {
        val run = AssessmentFixtures.run(spec, seed, clock, account.userId)
        account.db.runDao().upsertAggregate(run.toAggregate())
        return run
    }

    // 첫 측정을 마치고 기본으로 시작해 1단계 StageState가 있는 상태.
    private suspend fun withFirstLadder() {
        val first = insertRun(AssessmentFixtures.USER_12MIN.spec, seed = 1)
        val proposal = repository.saveValid(first.id, perceivedExertion = 3).getOrNull()!!
        assertEquals(DomainResult.Success(Unit), repository.choose(proposal.id, LadderChoice.DEFAULT))
    }

    private suspend fun reassessProposal(seed: Long): LadderReservation {
        val run = insertRun(AssessmentFixtures.SHORT_STOP_10S.spec, seed)
        return repository.saveValid(run.id, perceivedExertion = 3).getOrNull()!!
    }

    private suspend fun reservations() = stages.observeReservations().first().associateBy { it.id }

    @Test
    fun `재측정 제안 후 목표가 바뀌면 교체 예약을 만들지 않는다`() =
        runTest {
            withFirstLadder()
            val proposal = reassessProposal(seed = 2)
            val stageBefore = stages.observe().first()
            val outboxBefore = account.outbox()
            val profile =
                account.db
                    .userProfileDao()
                    .get(account.userId.toString())!!
                    .toDomain()
            account.db.userProfileDao().upsert(
                profile.copy(axis = Axis.DISTANCE, goal = Goal(Axis.DISTANCE, distanceMeters = 5_000.0)).toEntity(null, null),
            )

            assertEquals(
                DomainResult.Failure(DomainError.Conflict(AssessmentRepositoryImpl.ASSESSMENT_PROPOSAL_STALE)),
                repository.choose(proposal.id, LadderChoice.DEFAULT),
            )
            assertEquals(proposal, reservations().getValue(proposal.id))
            assertEquals(stageBefore, stages.observe().first())
            assertEquals(outboxBefore, account.outbox())
        }

    @Test
    fun `무효 측정은 체감 강도 없이 바로 저장하고 예약을 만들지 않는다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.INVALID_SHORT_DISTANCE.spec, seed = 1)
            val outboxBefore = account.outbox().size

            val saved = repository.saveInvalid(run.id).getOrNull()!!

            assertFalse(saved.valid)
            assertNull(saved.perceivedExertion)
            assertEquals("SHORT_DISTANCE", saved.invalidReason)
            assertEquals(
                saved,
                account.db
                    .stageDao()
                    .getMeasurementByRun(run.id.toString())!!
                    .toDomain(),
            )
            assertEquals(emptyList<LadderReservation>(), stages.observeReservations().first())
            assertEquals(1, account.outbox().size - outboxBefore)
            assertNull(stages.observe().first())
        }

    @Test
    fun `유효 측정은 saveInvalid로 저장하지 않는다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_12MIN.spec, seed = 1)

            assertEquals(
                DomainResult.Failure(DomainError.Validation(ValidationCodes.NOT_ALLOWED, "valid")),
                repository.saveInvalid(run.id),
            )
        }

    @Test
    fun `재측정 결과는 다음 스테이지 달리기에 적용할 제안이고 새로 짜기를 골라도 StageState는 그대로다`() =
        runTest {
            withFirstLadder()
            val stageBefore = stages.observe().first()
            val proposal = reassessProposal(seed = 2)

            assertEquals(ReservationBoundary.NEXT_STAGE_RUN, proposal.boundary)
            assertEquals(
                MeasurementType.REASSESSMENT,
                account.db
                    .stageDao()
                    .getMeasurement(proposal.measurementId.toString())!!
                    .type,
            )

            assertEquals(DomainResult.Success(Unit), repository.choose(proposal.id, LadderChoice.EASIER))

            val selected = reservations().getValue(proposal.id)
            assertEquals(LadderReservationStatus.RESERVED, selected.status)
            assertEquals(LadderChoice.EASIER, selected.choice)
            // 15분 - 10초 × 0.8 = 11분 52초 → 11분, 조금 쉽게 → 9분
            assertEquals(Goal(Axis.DURATION, durationMs = 540_000), selected.selectedFirstGoal)
            assertNull(selected.startStageNumber)
            assertEquals(stageBefore, stages.observe().first())
        }

    @Test
    fun `지금 스테이지 유지는 KEPT로 지금 목표를 남기고 앞선 RESERVED를 취소한다`() =
        runTest {
            withFirstLadder()
            val first = reassessProposal(seed = 2)
            repository.choose(first.id, LadderChoice.DEFAULT)
            val second = reassessProposal(seed = 3)

            repository.choose(second.id, LadderChoice.KEEP)

            val byId = reservations()
            assertEquals(LadderReservationStatus.CANCELLED, byId.getValue(first.id).status)
            assertEquals(LadderReservationStatus.KEPT, byId.getValue(second.id).status)
            assertEquals(stages.observe().first()!!.maintenanceGoal, byId.getValue(second.id).selectedFirstGoal)
        }

    @Test
    fun `무효 재측정과 고르지 않은 결과는 앞선 RESERVED를 바꾸지 않는다`() =
        runTest {
            withFirstLadder()
            val reserved = reassessProposal(seed = 2)
            repository.choose(reserved.id, LadderChoice.DEFAULT)

            val invalid = insertRun(AssessmentFixtures.INVALID_POOR_GPS.spec, seed = 3)
            repository.saveInvalid(invalid.id)
            reassessProposal(seed = 4)

            assertEquals(LadderReservationStatus.RESERVED, reservations().getValue(reserved.id).status)
        }

    @Test
    fun `repropose는 취소된 예약의 측정값과 지금 적용 중인 축·목표로 새 제안을 만든다`() =
        runTest {
            withFirstLadder()
            val reserved = reassessProposal(seed = 2)
            repository.choose(reserved.id, LadderChoice.DEFAULT)
            // 004 prepareStart가 축·목표 변경으로 예약을 취소했다(LadderReplacementRule.checkReservation = Cancel).
            val cancelled = reservations().getValue(reserved.id).copy(status = LadderReservationStatus.CANCELLED)
            account.db.stageDao().upsertReservations(listOf(cancelled.toEntity()))
            val distanceGoal = Goal(Axis.DISTANCE, distanceMeters = 5_000.0)
            // 이미 적용된 목표 변경을 준비한다. 활성 프로필의 patch는 예약 없이 축을 바꾸지 못한다.
            val profile =
                account.db
                    .userProfileDao()
                    .get(account.userId.toString())!!
                    .toDomain()
            account.db.userProfileDao().upsert(
                profile.copy(axis = Axis.DISTANCE, goal = distanceGoal).toEntity(null, null),
            )

            val renewed = repository.repropose(reserved.id).getOrNull()!!

            assertEquals(reserved.measurementId, renewed.measurementId)
            assertEquals(Axis.DISTANCE, renewed.axis)
            assertEquals(distanceGoal, renewed.goal)
            assertEquals(ReservationBoundary.NEXT_STAGE_RUN, renewed.boundary)
            assertEquals(LadderReservationStatus.AWAITING_SELECTION, reservations().getValue(renewed.id).status)
        }

    @Test
    fun `취소되지 않은 예약은 다시 제안하지 않는다`() =
        runTest {
            withFirstLadder()
            val reserved = reassessProposal(seed = 2)
            repository.choose(reserved.id, LadderChoice.DEFAULT)

            assertEquals(
                DomainResult.Failure(DomainError.Validation(ValidationCodes.INVALID_TRANSITION, "status")),
                repository.repropose(reserved.id),
            )
        }
}
