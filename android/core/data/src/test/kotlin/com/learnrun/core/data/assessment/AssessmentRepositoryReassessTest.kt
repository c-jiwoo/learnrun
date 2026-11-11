package com.learnrun.core.data.assessment

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.ProfileRepositoryImpl
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.assessment.model.ReassessmentOutcome
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.stage.DefaultJourneyRules
import com.learnrun.core.domain.stage.JourneyValidationException
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.fixtures.assessment.AssessmentFixtures
import com.learnrun.core.fixtures.assessment.AssessmentRunSpec
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
import java.time.Instant

// T107: 여정 중간 재측정 저장(FR-019·020, research R9). 수준·새 여정은 004 실제 규칙(DefaultReassessmentLevelRule)으로 판단한다.
// 첫 측정 1.8km/12분 → 늘리기 30분 여정 1단계에서 재측정한다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AssessmentRepositoryReassessTest {
    private val clock = FixedClock(Instant.parse("2026-10-20T03:00:00Z"), RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(107)
    private lateinit var account: TestAccount
    private lateinit var outbox: OutboxWriter
    private lateinit var stages: StageRepositoryImpl
    private lateinit var repository: AssessmentRepositoryImpl

    private val high = AssessmentFixtures.REASSESS_ABOVE_FIRST.spec
    private val low = AssessmentFixtures.REASSESS_BELOW_FIRST.spec

    @Before
    fun setUp() {
        account = TestAccount.open()
        runBlocking { saveProfile(Goal(Axis.DURATION, durationMs = 30 * MIN)) }
        outbox = OutboxWriter(ids)
        stages = StageRepositoryImpl(account.databases, outbox, clock, StageRuleEngineImpl())
        repository =
            AssessmentRepositoryImpl(
                account.databases,
                outbox,
                ids,
                stages,
                DefaultJourneyRules(),
                reassessmentJourneys = stages,
                profiles = ProfileRepositoryImpl(account.databases, outbox, clock, ids),
            )
        runBlocking {
            val first =
                repository
                    .saveValid(
                        insertRun(AssessmentFixtures.USER_12MIN.spec, seed = 1).id,
                        perceivedExertion = 3,
                    ).getOrNull()!!
            assertEquals(DomainResult.Success(Unit), repository.start(first.id))
        }
    }

    @After
    fun tearDown() = account.close()

    @Test
    fun `1단계 이상 수준이면 측정만 남기고 지금 수준을 알려 주며 스테이지는 그대로다`() =
        runTest {
            val before = stage()
            val run = insertRun(high, seed = 2)

            assertEquals(DomainResult.Success(null), repository.saveValid(run.id, perceivedExertion = 3))

            val measurement = account.db.stageDao().getMeasurementByRun(run.id.toString())!!
            assertEquals(MeasurementType.REASSESSMENT, measurement.type)
            assertEquals(before, stage())
            assertTrue(stages.observeReservations().first().none { it.status == LadderReservationStatus.AWAITING_SELECTION })
            val outcome = repository.observeReassessmentOutcome(run.id).filterNotNull().first()
            assertTrue((outcome as ReassessmentOutcome.Level).stageNumber >= 1)
        }

    @Test
    fun `1단계보다 낮으면 새 여정 제안을 남기고 시작하면 같은 트랜잭션에서 단계 1인 새 여정을 만든다`() =
        runTest {
            val before = stage()
            val run = insertRun(low, seed = 3)

            val proposal = repository.saveValid(run.id, perceivedExertion = 3).getOrNull()!!

            assertEquals(LadderReservationStatus.AWAITING_SELECTION, proposal.status)
            assertEquals(JourneyKind.HOLD, proposal.journeyKind)
            assertEquals(before, stage())
            val outcome = repository.observeReassessmentOutcome(run.id).filterNotNull().first() as ReassessmentOutcome.ProposeNewJourney
            assertEquals(proposal.recommendedFirstGoal, outcome.recommendation.firstGoal)

            assertEquals(DomainResult.Success(Unit), repository.start(proposal.id))

            val after = stage()
            assertEquals(1, after.currentStageNumber)
            assertNotEquals(before.ladderId, after.ladderId)
            assertNotEquals(before.journeyId, after.journeyId)
            assertEquals(JourneyKind.HOLD, after.journeyKind)
            assertEquals(proposal.measurementId, after.assessmentId)
            assertEquals(proposal.recommendedFirstGoal, after.maintenanceGoal)
            assertEquals(
                LadderReservationStatus.APPLIED,
                stages
                    .observeReservations()
                    .first()
                    .single { it.id == proposal.id }
                    .status,
            )
        }

    @Test
    fun `지금 여정 계속은 제안만 닫고 스테이지는 그대로다`() =
        runTest {
            val before = stage()
            val proposal = repository.saveValid(insertRun(low, seed = 4).id, perceivedExertion = 3).getOrNull()!!

            assertEquals(DomainResult.Success(Unit), repository.dismiss(proposal.id))

            assertEquals(
                LadderReservationStatus.CANCELLED,
                stages
                    .observeReservations()
                    .first()
                    .single { it.id == proposal.id }
                    .status,
            )
            assertEquals(before, stage())
        }

    @Test
    fun `두 번 저장해도 처음 만든 제안을 돌려주고 1단계 이상 재측정은 null이다`() =
        runTest {
            val lowRun = insertRun(low, seed = 5)
            val first = repository.saveValid(lowRun.id, perceivedExertion = 3).getOrNull()!!
            assertEquals(DomainResult.Success(first), repository.saveValid(lowRun.id, perceivedExertion = 3))

            val highRun = insertRun(high, seed = 6)
            assertEquals(DomainResult.Success(null), repository.saveValid(highRun.id, perceivedExertion = 3))
            assertEquals(DomainResult.Success(null), repository.saveValid(highRun.id, perceivedExertion = 3))
        }

    @Test
    fun `답하기 전 목표가 바뀌어도 지금 여정 기준으로 여전히 1단계보다 낮고 제안이 같으면 그대로 둔다`() =
        runTest {
            val proposal = repository.saveValid(insertRun(low, seed = 7).id, perceivedExertion = 3).getOrNull()!!
            val changed = UserProfile.initial(account.userId).copy(axis = Axis.DURATION, goal = Goal(Axis.DURATION, durationMs = 40 * MIN))
            val profiles = ProfileRepositoryImpl(account.databases, outbox, clock, ids)
            val refresher =
                PendingProposalRefresher(
                    account.databases,
                    outbox,
                    ids,
                    profiles,
                    DefaultJourneyRules(),
                    CoroutineScope(Dispatchers.Unconfined),
                )

            assertEquals(DomainResult.Success(null), refresher.refresh(changed))

            assertEquals(
                LadderReservationStatus.AWAITING_SELECTION,
                stages
                    .observeReservations()
                    .first()
                    .single { it.id == proposal.id }
                    .status,
            )
        }

    @Test
    fun `004 규칙이 지금 여정과 측정값을 받지 못하면 측정만 남기고 다시 재기를 안내한다`() =
        runTest {
            val failing =
                AssessmentRepositoryImpl(
                    account.databases,
                    outbox,
                    ids,
                    stages,
                    DefaultJourneyRules(),
                    reassessmentJourneys = stages,
                    levelRule = { _, _, _ -> throw JourneyValidationException(ValidationCodes.MISMATCH, "ladder") },
                    profiles = ProfileRepositoryImpl(account.databases, outbox, clock, ids),
                )
            val before = stage()
            val run = insertRun(low, seed = 8)

            assertEquals(
                DomainResult.Failure(AssessmentRepositoryImpl.JOURNEY_UNAVAILABLE),
                failing.saveValid(run.id, perceivedExertion = 3),
            )

            assertEquals(
                MeasurementType.REASSESSMENT,
                account.db
                    .stageDao()
                    .getMeasurementByRun(run.id.toString())!!
                    .type,
            )
            assertTrue(stages.observeReservations().first().none { it.status == LadderReservationStatus.AWAITING_SELECTION })
            assertEquals(before, stage())
            assertNull(failing.observeReassessmentOutcome(run.id).first())
        }

    @Test
    fun `여정 마지막 단계에서 다음 목표를 기다리는 중이면 수준을 판단하지 않고 측정을 다음 목표 정하기로 넘긴다`() =
        runTest {
            val current = stage()
            val ladder =
                account.db
                    .stageLadderDao()
                    .get(current.ladderId.toString())!!
                    .toDomain()
            account.db.stageDao().upsertStage(current.copy(currentStageNumber = ladder.maxStageNumber).toEntity())
            val awaiting = stage()
            val run = insertRun(low, seed = 9)

            assertEquals(DomainResult.Success(null), repository.saveValid(run.id, perceivedExertion = 3))

            val measurement = account.db.stageDao().getMeasurementByRun(run.id.toString())!!
            assertTrue(stages.observeReservations().first().none { it.status == LadderReservationStatus.AWAITING_SELECTION })
            assertEquals(awaiting, stage())
            assertEquals(
                ReassessmentOutcome.AwaitingNextGoal(Id.parse(measurement.id).getOrNull()!!),
                repository.observeReassessmentOutcome(run.id).filterNotNull().first(),
            )
        }

    private suspend fun stage(): StageState = stages.observe().first()!!

    private suspend fun insertRun(
        spec: AssessmentRunSpec,
        seed: Long,
    ): RunRecord {
        val run = AssessmentFixtures.run(spec, seed, clock, account.userId)
        account.db.runDao().upsertAggregate(run.toAggregate())
        return run
    }

    private suspend fun saveProfile(goal: Goal) {
        account.db.userProfileDao().upsert(
            UserProfile
                .initial(account.userId)
                .copy(axis = Axis.DURATION, goal = goal, weeklyFrequency = 3)
                .toEntity(null, null),
        )
    }

    companion object {
        private const val MIN = 60_000L
    }
}
