package com.learnrun.core.data.stage

import com.learnrun.core.data.assessment.AssessmentRepositoryImpl
import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.ProfileRepositoryImpl
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.stage.DefaultJourneyRules
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.fixtures.assessment.AssessmentFixtures
import com.learnrun.core.fixtures.assessment.AssessmentRunSpec
import com.learnrun.core.fixtures.assessment.Leg
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

// 002 T187 리뷰 반영: 앱 시작 때 프로필 최종 목표를 여정 목표로 한 번만 채우고 여정은 새로 만들지 않는다(FR-029).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class JourneyGoalProfileReconcilerTest {
    private val clock = FixedClock(Instant.parse("2026-10-20T03:00:00Z"), RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(187)
    private lateinit var account: TestAccount
    private lateinit var stages: StageRepositoryImpl
    private lateinit var reconciler: JourneyGoalProfileReconciler

    @Before
    fun setUp() {
        account = TestAccount.open()
        val outbox = OutboxWriter(ids)
        stages = StageRepositoryImpl(account.databases, outbox, clock, StageRuleEngineImpl())
        reconciler =
            JourneyGoalProfileReconciler(
                account.databases,
                ProfileRepositoryImpl(account.databases, outbox, clock, ids),
                CoroutineScope(Dispatchers.Unconfined),
            )
    }

    @After
    fun tearDown() = account.close()

    @Test
    fun `예전 여정의 비어 있는 최종 목표를 여정 목표로 한 번만 채우고 여정은 그대로다`() =
        runTest {
            startExtendJourney()
            // 2026-11-09 이전 규칙처럼 프로필 최종 목표를 비운다.
            saveProfile(Goal(Axis.DURATION, durationMs = 30 * MIN))
            val before = stages.observe().first()!!
            val ladder =
                account.db
                    .stageLadderDao()
                    .get(before.ladderId.toString())!!
                    .toDomain()

            assertEquals(DomainResult.Success(true), reconciler.reconcile())
            assertEquals(Goal(Axis.DURATION, durationMs = 30 * MIN, distanceMeters = ladder.journeyGoal?.distanceMeters), profile().goal)

            // 두 번째부터는 쓰지 않는다.
            val filled = profile()
            assertEquals(DomainResult.Success(false), reconciler.reconcile())
            assertEquals(filled, profile())
            assertEquals(before.ladderId, stages.observe().first()!!.ladderId)
        }

    @Test
    fun `사용자가 정한 최종 목표가 있거나 고정값이 다르면 프로필을 고치지 않는다`() =
        runTest {
            startExtendJourney()
            val userGoal = Goal(Axis.DURATION, durationMs = 30 * MIN, distanceMeters = 5_000.0)
            saveProfile(userGoal)
            assertEquals(DomainResult.Success(false), reconciler.reconcile())
            assertEquals(userGoal, profile().goal)

            val otherFixed = Goal(Axis.DURATION, durationMs = 40 * MIN)
            saveProfile(otherFixed)
            assertEquals(DomainResult.Success(false), reconciler.reconcile())
            assertEquals(otherFixed, profile().goal)
        }

    @Test
    fun `여정이 없으면 아무것도 하지 않는다`() =
        runTest {
            saveProfile(Goal(Axis.DURATION, durationMs = 30 * MIN))
            assertEquals(DomainResult.Success(false), reconciler.reconcile())
        }

    // 시간 고정 30분, 3km/20분 측정으로 늘리기 첫 여정을 시작한다.
    private suspend fun startExtendJourney() {
        saveProfile(Goal(Axis.DURATION, durationMs = 30 * MIN))
        val outbox = OutboxWriter(ids)
        val assessments =
            AssessmentRepositoryImpl(
                account.databases,
                outbox,
                ids,
                stages,
                DefaultJourneyRules(),
                profiles = ProfileRepositoryImpl(account.databases, outbox, clock, ids),
            )
        val spec = AssessmentRunSpec(legs = listOf(Leg.Move(20 * MIN, 20 * MIN / 3_000.0)))
        val run = AssessmentFixtures.run(spec, 1, clock, account.userId)
        account.db.runDao().upsertAggregate(run.toAggregate())
        val proposal = assessments.saveValid(run.id, perceivedExertion = 3).getOrNull()!!
        assertEquals(DomainResult.Success(Unit), assessments.start(proposal.id))
    }

    private suspend fun saveProfile(goal: Goal) {
        account.db.userProfileDao().upsert(
            UserProfile
                .initial(account.userId)
                .copy(axis = Axis.DURATION, goal = goal, weeklyFrequency = 3)
                .toEntity(null, null),
        )
    }

    private suspend fun profile(): UserProfile =
        account.db
            .userProfileDao()
            .get(account.userId.toString())!!
            .toDomain()

    private companion object {
        const val MIN = 60_000L
    }
}
