package com.learnrun.core.data.assessment

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.repository.ProfileRepositoryImpl
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.stage.ReservationCheck
import com.learnrun.core.fixtures.assessment.AssessmentFixtures
import com.learnrun.core.fixtures.assessment.FakeLadderReplacementRule
import com.learnrun.core.fixtures.assessment.FakeLadderRules
import com.learnrun.core.fixtures.fake.FakeStageRuleEngine
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

// T040: 선택 전 축·목표가 바뀌면 대기 제안을 취소하고 같은 측정값으로 새 제안을 만든다(quickstart 2-11)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PendingProposalRefresherTest {
    private val clock = FixedClock(Instant.parse("2026-10-20T03:00:00Z"), RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(40)
    private val rules = FakeLadderRules()
    private val replacement = FakeLadderReplacementRule()
    private lateinit var account: TestAccount
    private lateinit var stages: StageRepositoryImpl
    private lateinit var repository: AssessmentRepositoryImpl
    private lateinit var refresher: PendingProposalRefresher

    @Before
    fun setUp() {
        account = TestAccount.open()
        val outbox = OutboxWriter(ids)
        val profiles = ProfileRepositoryImpl(account.databases, outbox, clock, ids)
        stages = StageRepositoryImpl(account.databases, outbox, clock, FakeStageRuleEngine(SeededIdGenerator(7)))
        repository = AssessmentRepositoryImpl(account.databases, outbox, clock, ids, stages, profiles, rules)
        refresher =
            PendingProposalRefresher(account.databases, outbox, ids, profiles, rules, replacement, CoroutineScope(Dispatchers.Unconfined))
    }

    @After
    fun tearDown() = account.close()

    private fun profile(
        axis: Axis,
        goal: Goal?,
    ) = UserProfile.initial(account.userId).copy(experience = Experience.PAST, axis = axis, goal = goal, weeklyFrequency = 3)

    private suspend fun savedProposal() =
        AssessmentFixtures.run(AssessmentFixtures.USER_12MIN.spec, 1, clock, account.userId).let { run ->
            account.db.runDao().upsertAggregate(run.toAggregate())
            repository.saveValid(run.id, perceivedExertion = 3).getOrNull()!!
        }

    @Test
    fun `선택 전 축이 바뀌면 대기 제안을 취소하고 같은 측정값으로 새 축 제안을 만든다`() =
        runTest {
            val old = savedProposal()
            val distanceGoal = Goal(Axis.DISTANCE, distanceMeters = 3_000.0)

            val renewed = refresher.refresh(profile(Axis.DISTANCE, distanceGoal)).getOrNull()!!

            val byId = stages.observeReservations().first().associateBy { it.id }
            assertEquals(LadderReservationStatus.CANCELLED, byId.getValue(old.id).status)
            assertEquals(LadderReservationStatus.AWAITING_SELECTION, byId.getValue(renewed.id).status)
            assertEquals(old.measurementId, renewed.measurementId)
            assertEquals(Axis.DISTANCE, renewed.axis)
            assertEquals(distanceGoal, renewed.goal)
            // 1,800m × 0.8 = 1,440m
            assertEquals(Goal(Axis.DISTANCE, distanceMeters = 1_440.0), renewed.recommendedFirstGoal)
        }

    @Test
    fun `축·목표가 그대로면 제안을 그대로 둔다`() =
        runTest {
            val old = savedProposal()

            val result = refresher.refresh(profile(Axis.DURATION, null))

            assertEquals(DomainResult.Success(null), result)
            assertEquals(listOf(old), stages.observeReservations().first())
        }

    @Test
    fun `004가 Keep이라 판단하면 제안을 그대로 둔다`() =
        runTest {
            val old = savedProposal()
            replacement.override = ReservationCheck.Keep

            refresher.refresh(profile(Axis.DISTANCE, Goal(Axis.DISTANCE, distanceMeters = 3_000.0)))

            assertEquals(listOf(old), stages.observeReservations().first())
        }

    @Test
    fun `004 규칙이 없으면 판단하지 않는다`() =
        runTest {
            val old = savedProposal()
            val outbox = OutboxWriter(ids)
            val without =
                PendingProposalRefresher(
                    account.databases,
                    outbox,
                    ids,
                    ProfileRepositoryImpl(account.databases, outbox, clock, ids),
                    rules,
                    null,
                    CoroutineScope(Dispatchers.Unconfined),
                )

            assertNull(without.refresh(profile(Axis.DISTANCE, Goal(Axis.DISTANCE, distanceMeters = 3_000.0))).getOrNull())
            assertEquals(listOf(old), stages.observeReservations().first())
        }

    @Test
    fun `목표 없는 시간 축 제안은 체중 줄이기로 바뀌어도 그대로 둔다`() =
        runTest {
            val old = savedProposal()
            val weight = Goal(Axis.WEIGHT, targetWeightKg = 63.0)

            assertEquals(DomainResult.Success(null), refresher.refresh(profile(Axis.WEIGHT, weight)))
            assertEquals(listOf(old), stages.observeReservations().first())
        }

    @Test
    fun `목표 시간이 있던 제안은 체중 줄이기로 바뀌면 목표 없는 시간 축 제안으로 바꾼다`() =
        runTest {
            savedProposal()
            val withGoal = refresher.refresh(profile(Axis.DURATION, Goal(Axis.DURATION, durationMs = 1_800_000))).getOrNull()!!

            val renewed = refresher.refresh(profile(Axis.WEIGHT, Goal(Axis.WEIGHT, targetWeightKg = 63.0))).getOrNull()!!

            val byId = stages.observeReservations().first().associateBy { it.id }
            assertEquals(LadderReservationStatus.CANCELLED, byId.getValue(withGoal.id).status)
            assertEquals(LadderReservationStatus.AWAITING_SELECTION, byId.getValue(renewed.id).status)
            assertEquals(withGoal.measurementId, renewed.measurementId)
            assertEquals(Axis.DURATION, renewed.axis)
            assertNull(renewed.goal)
        }
}
