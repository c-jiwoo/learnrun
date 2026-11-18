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
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.stage.DefaultJourneyRules
import com.learnrun.core.domain.stage.JourneyGoalUnreachableException
import com.learnrun.core.domain.stage.JourneyPreview
import com.learnrun.core.domain.stage.JourneyRules
import com.learnrun.core.domain.stage.ProfileStageTarget
import com.learnrun.core.fixtures.assessment.AssessmentFixtures
import com.learnrun.core.fixtures.fake.FakeStageRuleEngine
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

// T040·T094·T101: 답하기 전 축·고정값·목표 기록이 바뀌면 대기 제안을 취소하고 같은 측정값으로 새 제안을 만든다(quickstart 2-11, 002 FR-019).
// 바뀌었는지는 같은 측정값을 지금 목표로 004 규칙에 다시 넣어 얻은 축·고정값·최종 목표로 판단한다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PendingProposalRefresherTest {
    private val clock = FixedClock(Instant.parse("2026-10-20T03:00:00Z"), RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(40)
    private val rules = DefaultJourneyRules()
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
        repository = AssessmentRepositoryImpl(account.databases, outbox, ids, stages, rules, profiles = profiles)
        refresher = PendingProposalRefresher(account.databases, outbox, ids, profiles, rules, CoroutineScope(Dispatchers.Unconfined))
    }

    @After
    fun tearDown() = account.close()

    private fun profile(
        axis: Axis,
        goal: Goal?,
        weeklyFrequency: Int = 3,
    ) = UserProfile.initial(account.userId).copy(experience = Experience.PAST, axis = axis, goal = goal, weeklyFrequency = weeklyFrequency)

    // 프로필이 없으면 측정 시작 조건(시간 고정, 목표 없음 → 30분)으로 제안한다.
    private suspend fun savedProposal() =
        AssessmentFixtures.run(AssessmentFixtures.USER_12MIN.spec, 1, clock, account.userId).let { run ->
            account.db.runDao().upsertAggregate(run.toAggregate())
            repository.saveValid(run.id, perceivedExertion = 3).getOrNull()!!
        }

    @Test
    fun `답하기 전 축이 바뀌면 대기 제안을 취소하고 같은 측정값으로 새 고정값 제안을 만든다`() =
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
            assertEquals(JourneyKind.REDUCE, renewed.journeyKind)
        }

    @Test
    fun `축·고정값이 그대로면 제안을 그대로 둔다`() =
        runTest {
            val old = savedProposal()

            // 목표 없는 시간 고정은 30분이라 30분을 직접 적어도 같은 제안이다.
            assertEquals(DomainResult.Success(null), refresher.refresh(profile(Axis.DURATION, null)))
            assertEquals(DomainResult.Success(null), refresher.refresh(profile(Axis.DURATION, Goal(Axis.DURATION, durationMs = 1_800_000))))
            assertEquals(listOf(old), stages.observeReservations().first())
        }

    @Test
    fun `주간 빈도만 바뀌면 제안을 그대로 둔다`() =
        runTest {
            val old = savedProposal()

            assertEquals(DomainResult.Success(null), refresher.refresh(profile(Axis.DURATION, null, weeklyFrequency = 5)))
            assertEquals(listOf(old), stages.observeReservations().first())
        }

    @Test
    fun `시간 고정 30분 제안은 체중 줄이기로 바뀌어도 그대로 둔다`() =
        runTest {
            val old = savedProposal()

            assertEquals(DomainResult.Success(null), refresher.refresh(profile(Axis.WEIGHT, Goal(Axis.WEIGHT, targetWeightKg = 63.0))))
            assertEquals(listOf(old), stages.observeReservations().first())
        }

    @Test
    fun `고정 시간이 바뀐 제안은 체중 줄이기로 바뀌면 다시 30분 제안으로 바꾼다`() =
        runTest {
            savedProposal()
            val longer = refresher.refresh(profile(Axis.DURATION, Goal(Axis.DURATION, durationMs = 2_400_000))).getOrNull()!!

            val renewed = refresher.refresh(profile(Axis.WEIGHT, Goal(Axis.WEIGHT, targetWeightKg = 63.0))).getOrNull()!!

            val byId = stages.observeReservations().first().associateBy { it.id }
            assertEquals(Goal(Axis.DURATION, durationMs = 2_400_000), longer.goal)
            assertEquals(LadderReservationStatus.CANCELLED, byId.getValue(longer.id).status)
            assertEquals(LadderReservationStatus.AWAITING_SELECTION, byId.getValue(renewed.id).status)
            assertEquals(longer.measurementId, renewed.measurementId)
            assertEquals(Goal(Axis.DURATION, durationMs = 1_800_000), renewed.goal)
        }

    @Test
    fun `바뀐 목표로 여정을 풀 수 없으면 오래된 제안을 닫는다`() =
        runTest {
            val old = savedProposal()

            // 002 T170 전에는 거리 고정에 거리 값이 없으면 004가 여정을 풀지 못한다.
            assertEquals(DomainResult.Success(null), refresher.refresh(profile(Axis.DISTANCE, null)))
            assertEquals(
                LadderReservationStatus.CANCELLED,
                stages
                    .observeReservations()
                    .first()
                    .single { it.id == old.id }
                    .status,
            )
        }

    // 2026-11-09(003 T139): 가장 긴 연속 구간을 쓰지 않으므로 측정 run이 없어도 측정 결과로 다시 판단한다.
    @Test
    fun `측정 run이 없어도 바뀐 목표로 다시 판단해 새 제안을 만든다`() =
        runTest {
            val old = savedProposal()
            deleteRunOf(old)

            val renewed = refresher.refresh(profile(Axis.DISTANCE, Goal(Axis.DISTANCE, distanceMeters = 3_000.0))).getOrNull()!!

            assertEquals(Axis.DISTANCE, renewed.axis)
            assertEquals(old.measurementId, renewed.measurementId)
            assertEquals(
                LadderReservationStatus.CANCELLED,
                stages
                    .observeReservations()
                    .first()
                    .single { it.id == old.id }
                    .status,
            )
        }

    // 측정 run이 없고 축이 바뀌었는데 004가 새 목표로 여정을 풀지 못하면, 옛 목표 제안을 남기지 않고 닫는다.
    @Test
    fun `측정 run이 없고 바뀐 목표로 여정을 풀 수 없으면 대기 제안을 닫는다`() =
        runTest {
            val old = savedProposal()
            deleteRunOf(old)
            val unsolvable =
                object : JourneyRules by DefaultJourneyRules() {
                    override fun firstJourney(
                        measurement: MeasurementResult,
                        target: ProfileStageTarget,
                    ): JourneyPreview = throw JourneyGoalUnreachableException("unreachable")
                }
            val outbox = OutboxWriter(ids)
            val failing =
                PendingProposalRefresher(
                    account.databases,
                    outbox,
                    ids,
                    ProfileRepositoryImpl(account.databases, outbox, clock, ids),
                    unsolvable,
                    CoroutineScope(Dispatchers.Unconfined),
                )

            assertEquals(DomainResult.Success(null), failing.refresh(profile(Axis.DISTANCE, Goal(Axis.DISTANCE, distanceMeters = 3_000.0))))

            assertEquals(
                LadderReservationStatus.CANCELLED,
                stages
                    .observeReservations()
                    .first()
                    .single { it.id == old.id }
                    .status,
            )
            assertEquals(1, stages.observeReservations().first().size)
        }

    private suspend fun deleteRunOf(reservation: LadderReservation) {
        account.db.runDao().deleteRun(
            account.db
                .stageDao()
                .getMeasurement(reservation.measurementId.toString())!!
                .runId,
        )
    }
}
