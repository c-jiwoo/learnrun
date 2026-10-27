package com.learnrun.core.data.assessment

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.ProfileRepositoryImpl
import com.learnrun.core.data.repository.RepositoryFixtures
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.assessment.LadderRecommender
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.stage.DefaultLadderRules
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.fixtures.assessment.AssessmentFixtures
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/** T064: 003 저장·선택과 실제 004 규칙·001 Room 출발 준비를 연결한다. 가짜 교체 엔진을 사용하지 않는다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReservationApplyIntegrationTest {
    private lateinit var account: TestAccount
    private lateinit var stages: StageRepositoryImpl
    private lateinit var assessment: AssessmentRepositoryImpl
    private val clock = FixedClock(Instant.parse("2026-10-27T03:00:00Z"), RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(3064)
    private val rules = DefaultLadderRules()

    @Before fun setUp() {
        account = TestAccount.open()
        val outbox = OutboxWriter(ids)
        stages = StageRepositoryImpl(account.databases, outbox, clock, StageRuleEngineImpl(), ids)
        assessment =
            AssessmentRepositoryImpl(
                account.databases,
                outbox,
                clock,
                ids,
                stages,
                ProfileRepositoryImpl(account.databases, outbox, clock, ids),
                rules,
            )
        runBlocking {
            account.db.userProfileDao().upsert(
                UserProfile
                    .initial(
                        account.userId,
                    ).copy(axis = Axis.DURATION, goal = Goal(Axis.DURATION, durationMs = 1_800_000), weeklyFrequency = 3)
                    .toEntity(null, null),
            )
        }
    }

    @After fun tearDown() = account.close()

    @Test fun `004 실제 수치 규칙에서도 003 추천 golden 표본이 일치한다`() {
        for (sample in AssessmentFixtures.US2) {
            val measurement = AssessmentFixtures.measurement(sample, account.userId, ids.newId(), ids.newId(), clock.now())
            assertEquals(
                sample.name,
                sample.expected,
                LadderRecommender.recommend(measurement, sample.axis, sample.goal, sample.targetDistanceMeters, rules),
            )
        }
    }

    private suspend fun reserveAtEight(): LadderReservation {
        val goal =
            account.db
                .userProfileDao()
                .get(account.userId.toString())!!
                .toDomain()
                .goal
        val first = AssessmentFixtures.run(AssessmentFixtures.USER_8MIN.spec.copy(goal = goal), 1, clock, account.userId)
        account.db.runDao().upsertAggregate(first.toAggregate())
        val initial = assessment.saveValid(first.id, 3).getOrNull()!!
        assertEquals(DomainResult.Success(Unit), assessment.choose(initial.id, LadderChoice.DEFAULT))
        val stage = stages.observe().first()!!
        val ladder =
            account.db
                .stageLadderDao()
                .get(stage.ladderId.toString())!!
                .toDomain()
        val step = LadderCalculator().stepAt(ladder, 8)!!
        account.db.stageDao().upsertStage(
            stage
                .copy(
                    currentStageNumber = 8,
                    maintenanceGoal = step.maintenanceGoal,
                    challengeGoal = step.challengeGoal,
                    targetPace = step.paceRange,
                ).toEntity(),
        )
        val run = AssessmentFixtures.run(AssessmentFixtures.SHORT_STOP_10S.spec.copy(goal = goal), 2, clock, account.userId)
        account.db.runDao().upsertAggregate(run.toAggregate())
        val proposal = assessment.saveValid(run.id, 3).getOrNull()!!
        val before = stages.observe().first()
        assertEquals(DomainResult.Success(Unit), assessment.choose(proposal.id, LadderChoice.DEFAULT))
        assertEquals(before, stages.observe().first())
        return stages.observeReservations().first().single { it.id == proposal.id }
    }

    private suspend fun prepare() =
        stages.prepareStart(
            RepositoryFixtures.maintenanceStart(ids.newId(), clock.now()).copy(selection = RunSelection(RunSlotKind.MAINTENANCE)),
        )

    @Test fun `실제 출발 준비는 빈도만 바뀌면 예약을 유지하고 9단계에 적용하며 이력을 보존한다`() =
        runTest {
            val reserved = reserveAtEight()
            val old = stages.observe().first()!!
            val profile =
                account.db
                    .userProfileDao()
                    .get(account.userId.toString())!!
                    .toDomain()
            account.db.userProfileDao().upsert(profile.copy(weeklyFrequency = 2).toEntity(null, null))
            val oldRuns =
                account.db
                    .runDao()
                    .observePage(listOf(RunKind.ASSESSMENT), null, null, null, 20)
                    .first()
            val measurements = assessment.observeHistory().first()

            val prepared = prepare()
            assertTrue("$prepared", prepared is DomainResult.Success)
            val applied = stages.observeReservations().first().single { it.id == reserved.id }
            assertEquals(LadderReservationStatus.APPLIED, applied.status)
            assertEquals(9, applied.startStageNumber)
            assertEquals(9, prepared.getOrNull()!!.currentStageNumber)
            assertEquals(9, stages.observe().first()!!.firstStageNumber)
            assertEquals(reserved.selectedFirstGoal, stages.observe().first()!!.maintenanceGoal)
            assertNotNull(account.db.stageLadderDao().get(old.ladderId.toString()))
            assertEquals(
                oldRuns,
                account.db
                    .runDao()
                    .observePage(listOf(RunKind.ASSESSMENT), null, null, null, 20)
                    .first(),
            )
            assertEquals(measurements, assessment.observeHistory().first())
            assertEquals(
                1,
                account.db
                    .stageDao()
                    .observeHistory(account.userId.toString())
                    .first()
                    .size,
            )
        }

    @Test fun `출발 전 축과 목표가 바뀌면 실제 004 규칙이 재측정 예약을 취소한다`() =
        runTest {
            val reserved = reserveAtEight()
            val profile =
                account.db
                    .userProfileDao()
                    .get(account.userId.toString())!!
                    .toDomain()
            account.db.userProfileDao().upsert(
                profile.copy(axis = Axis.DISTANCE, goal = Goal(Axis.DISTANCE, distanceMeters = 5_000.0)).toEntity(null, null),
            )
            val prepared = prepare()
            assertTrue("$prepared", prepared is DomainResult.Success)
            assertEquals(
                LadderReservationStatus.CANCELLED,
                stages
                    .observeReservations()
                    .first()
                    .single { it.id == reserved.id }
                    .status,
            )
            assertEquals(Axis.DISTANCE, prepared.getOrNull()!!.axis)
            assertEquals(Axis.DISTANCE, stages.observe().first()!!.axis)
        }
}
