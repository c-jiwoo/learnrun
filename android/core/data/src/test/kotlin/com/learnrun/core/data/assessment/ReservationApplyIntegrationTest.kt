package com.learnrun.core.data.assessment

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.stage.DefaultJourneyRules
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.model.StageLadder
import com.learnrun.core.fixtures.assessment.AssessmentFixtures
import com.learnrun.core.fixtures.assessment.AssessmentRunSpec
import com.learnrun.core.fixtures.assessment.Leg
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/**
 * T120·T130: 004 실제 여정 규칙(DefaultJourneyRules·DefaultReassessmentLevelRule)으로 측정 저장부터 여정 생성까지 잇는다.
 * spec 예시(3km/20분 → 30분 동안 3.97km, 4km/26분 → 10km 75:59)가 그대로 나오고, 첫 측정 "시작"과 재측정 "새 여정 시작"이
 * 단계 번호 1인 여정을 만들며, 고른 중간 목표가 여정 목표로 저장되는지 본다. 교체 예약(`prepareStart`·`checkReservation`)은 없다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReservationApplyIntegrationTest {
    private val clock = FixedClock(Instant.parse("2026-10-20T03:00:00Z"), RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(130)
    private lateinit var account: TestAccount
    private lateinit var stages: StageRepositoryImpl
    private lateinit var repository: AssessmentRepositoryImpl

    @Before
    fun setUp() {
        account = TestAccount.open()
        val outbox = OutboxWriter(ids)
        stages = StageRepositoryImpl(account.databases, outbox, clock, StageRuleEngineImpl())
        repository = AssessmentRepositoryImpl(account.databases, outbox, ids, stages, DefaultJourneyRules(), reassessmentJourneys = stages)
    }

    @After
    fun tearDown() = account.close()

    @Test
    fun `3km를 20분에 달리면 30분 고정 늘리기 1단계는 30분 동안 3_97km다`() =
        runTest {
            saveProfile(Axis.DURATION, Goal(Axis.DURATION, durationMs = 30 * MIN))
            val proposal = repository.saveValid(insertRun(run(20 * MIN, 3_000.0), seed = 1).id, perceivedExertion = 3).getOrNull()!!

            assertEquals(JourneyKind.EXTEND, proposal.journeyKind)
            assertEquals(Goal(Axis.DURATION, durationMs = 30 * MIN, distanceMeters = 3_970.0), proposal.recommendedFirstGoal)
            assertEquals(AssessmentFixtures.JOURNEY_EXTEND_30MIN.expected.firstGoal, proposal.recommendedFirstGoal)
        }

    @Test
    fun `4km를 26분에 달리면 10km 고정 줄이기 1단계는 10km 75분 59초다`() =
        runTest {
            saveProfile(Axis.DISTANCE, Goal(Axis.DISTANCE, distanceMeters = 10_000.0))
            val proposal = repository.saveValid(insertRun(run(26 * MIN, 4_000.0), seed = 2).id, perceivedExertion = 3).getOrNull()!!

            assertEquals(JourneyKind.REDUCE, proposal.journeyKind)
            assertEquals(Goal(Axis.DISTANCE, distanceMeters = 10_000.0, targetTimeMs = 75 * MIN + 59_000), proposal.recommendedFirstGoal)
            assertEquals(AssessmentFixtures.JOURNEY_REDUCE_10KM.expected.firstGoal, proposal.recommendedFirstGoal)
        }

    @Test
    fun `첫 측정 시작과 재측정 새 여정 시작은 모두 단계 번호 1인 여정을 만든다`() =
        runTest {
            saveProfile(Axis.DURATION, Goal(Axis.DURATION, durationMs = 30 * MIN))
            val first = repository.saveValid(insertRun(run(20 * MIN, 3_000.0), seed = 3).id, perceivedExertion = 3).getOrNull()!!
            assertEquals(DomainResult.Success(Unit), repository.start(first.id))
            val firstStage = stage()
            assertEquals(1, firstStage.currentStageNumber)
            assertEquals(1, ladder(firstStage).firstStageNumber)

            val low =
                repository
                    .saveValid(
                        insertRun(AssessmentFixtures.REASSESS_BELOW_FIRST.spec, seed = 4).id,
                        perceivedExertion = 3,
                    ).getOrNull()!!
            assertEquals(DomainResult.Success(Unit), repository.start(low.id))

            val renewed = stage()
            assertEquals(1, renewed.currentStageNumber)
            assertEquals(1, ladder(renewed).firstStageNumber)
            assertTrue(renewed.ladderId != firstStage.ladderId)
            assertEquals(low.measurementId, renewed.assessmentId)
        }

    @Test
    fun `30단계로 최종 목표에 못 닿을 때 고른 중간 목표가 여정 목표이자 최종 목표로 저장된다`() =
        runTest {
            // 30분 동안 8km는 3km/20분 1단계(3.97km)에서 30단계로 닿지 않는다.
            saveProfile(Axis.DURATION, Goal(Axis.DURATION, durationMs = 30 * MIN, distanceMeters = 8_000.0))
            val run = insertRun(run(20 * MIN, 3_000.0), seed = 5)
            val proposal = repository.saveValid(run.id, perceivedExertion = 3).getOrNull()!!
            val options =
                repository
                    .observeProposal(proposal.id)
                    .first()!!
                    .recommendation!!
                    .intermediateOptions
            // 늘리기·줄이기 후보는 닿을 수 있는 가장 어려운 값 하나다(2026-11-09, 004 FR-010).
            assertEquals(1, options.size)
            val chosen = options.single()

            assertEquals(DomainResult.Success(Unit), repository.start(proposal.id, chosen))

            val ladder = ladder(stage())
            // 고른 값이 곧 최종 목표라 중간 목표가 아니다(목표 하나로 합치기).
            assertEquals(false, ladder.intermediateGoal)
            assertEquals(chosen, ladder.journeyGoal)
            assertEquals(chosen.distanceMeters, ladder.finalTargetDistanceMeters)
            // 서버 profileMatches: 사다리에 남기는 적용 프로필도 고른 값으로 합친 목표여야 서버가 받는다.
            assertEquals(Goal(Axis.DURATION, durationMs = 30 * MIN, distanceMeters = chosen.distanceMeters), ladder.appliedProfileGoal?.goal)
        }

    private suspend fun stage(): StageState = stages.observe().first()!!

    private suspend fun ladder(state: StageState): StageLadder =
        account.db
            .stageLadderDao()
            .get(state.ladderId.toString())!!
            .toDomain()

    // [durationMs] 동안 [meters]를 같은 페이스로 쉬지 않고 달린 측정.
    private fun run(
        durationMs: Long,
        meters: Double,
    ) = AssessmentRunSpec(legs = listOf(Leg.Move(durationMs, durationMs / meters)))

    private suspend fun insertRun(
        spec: AssessmentRunSpec,
        seed: Long,
    ): RunRecord {
        val run = AssessmentFixtures.run(spec, seed, clock, account.userId)
        account.db.runDao().upsertAggregate(run.toAggregate())
        return run
    }

    private suspend fun saveProfile(
        axis: Axis,
        goal: Goal,
    ) {
        account.db.userProfileDao().upsert(
            UserProfile
                .initial(account.userId)
                .copy(axis = axis, goal = goal, weeklyFrequency = 3)
                .toEntity(null, null),
        )
    }

    private companion object {
        const val MIN = 60_000L
    }
}
