package com.learnrun.core.data.assessment

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.ProfileRepositoryImpl
import com.learnrun.core.data.repository.RepositoryFixtures
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReplacementHistory
import com.learnrun.core.domain.model.stage.LadderReplacementReason
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.StageRuleEngine
import com.learnrun.core.domain.port.StartDecision
import com.learnrun.core.domain.stage.DefaultLadderReplacementRule
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.LadderRules
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.WeeklyPreparationContext
import com.learnrun.core.fixtures.assessment.AssessmentFixtures
import com.learnrun.core.fixtures.assessment.FakeLadderRules
import com.learnrun.core.fixtures.fake.FakeStageRuleEngine
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Ignore
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/**
 * T049: FR-020. 현재 8단계에서 "새로 짜기"를 고르면 다음 스테이지 달리기 출발 때(004 prepareStart) 9단계부터 새 사다리가 적용되고,
 * 이전 달리기·단계 기록·측정 이력은 그대로 남는다. 012 XP·연속 기록은 아직 구현이 없어 여기서 보지 않는다(tasks.md 협의 사항).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReassessmentPreservesHistoryTest {
    private val clock = FixedClock(Instant.parse("2026-10-20T03:00:00Z"), RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(49)
    private val rules = FakeLadderRules()
    private lateinit var account: TestAccount
    private lateinit var stages: StageRepositoryImpl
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
        stages = StageRepositoryImpl(account.databases, outbox, clock, ApplyReservedRuleEngine(SeededIdGenerator(9), rules))
        repository =
            AssessmentRepositoryImpl(
                account.databases,
                outbox,
                clock,
                ids,
                stages,
                ProfileRepositoryImpl(account.databases, outbox, clock, ids),
                rules,
                DefaultLadderReplacementRule(),
            )
    }

    @After
    fun tearDown() = account.close()

    @Test
    @Ignore("[1.6.0-보류] 재측정 RESERVED 경로 제거(001 T222). 003 T108에서 새 여정 시작 기준으로 다시 씀")
    fun `새로 짜기는 다음 스테이지 달리기 출발 때 9단계로 이어 붙이고 이전 기록을 지우지 않는다`() =
        runTest {
            val firstRun = AssessmentFixtures.run(AssessmentFixtures.USER_12MIN.spec, 1, clock, account.userId)
            account.db.runDao().upsertAggregate(firstRun.toAggregate())
            val first = repository.saveValid(firstRun.id, perceivedExertion = 3).getOrNull()!!
            assertEquals(DomainResult.Success(Unit), repository.choose(first.id, LadderChoice.DEFAULT))
            // 004가 8단계까지 올려 둔 상태와 그동안의 스테이지 달리기.
            val stage8 =
                stages.observe().first()!!.copy(
                    currentStageNumber = 8,
                    maintenanceGoal = Goal(Axis.DURATION, durationMs = 1_200_000),
                )
            account.db.stageDao().upsertStage(stage8.toEntity())
            val stageRun = RunFixtures.fullRun(RunFixtures.runId(7))
            account.db.runDao().upsertAggregate(stageRun.toAggregate())

            val reRun = AssessmentFixtures.run(AssessmentFixtures.SHORT_STOP_10S.spec, 2, clock, account.userId)
            account.db.runDao().upsertAggregate(reRun.toAggregate())
            val proposal = repository.saveValid(reRun.id, perceivedExertion = 3).getOrNull()!!
            repository.choose(proposal.id, LadderChoice.DEFAULT)
            assertEquals(stage8, stages.observe().first())

            // 이 테스트는 Phase 8 교체를 대역으로 모델링한다. 출발 선택 재해석에 필요한 불변 사다리도 준비한다.
            val reserved = stages.observeReservations().first().single { it.id == proposal.id }
            account.db.stageLadderDao().insert(replacementLadder(stage8, reserved, clock).toEntity())

            assertNotNull(
                stages.prepareStart(RepositoryFixtures.maintenanceStart(RunFixtures.runId(8), startedAt = clock.now())).getOrNull(),
            )

            val stage = stages.observe().first()!!
            assertEquals(9, stage.currentStageNumber)
            assertEquals(9, stage.firstStageNumber)
            assertEquals(proposal.recommendedFirstGoal, stage.maintenanceGoal)
            val applied = stages.observeReservations().first().first { it.id == proposal.id }
            assertEquals(LadderReservationStatus.APPLIED, applied.status)
            assertEquals(9, applied.startStageNumber)
            val history =
                account.db
                    .stageDao()
                    .observeHistory(account.userId.toString())
                    .first()
                    .map { it.toDomain() }
            assertEquals(listOf(8 to 9), history.map { it.previousLastStageNumber to it.newStartStageNumber })
            // 이전 달리기와 측정 이력은 그대로다.
            assertEquals(
                stageRun,
                account.db
                    .runDao()
                    .getAggregate(stageRun.id.toString())!!
                    .toDomain(),
            )
            assertEquals(
                setOf(firstRun.id, reRun.id),
                repository
                    .observeHistory()
                    .first()
                    .map { it.runId }
                    .toSet(),
            )
        }
}

/**
 * 004 출발 전 평가 대역. 가장 최근 RESERVED 예약을 다음 스테이지 달리기 출발 때 적용한다.
 * 새 사다리 첫 단계는 실제 도달한 현재 단계 + 1이고(FR-020, research R10) 교체 이력을 남긴다.
 */
private class ApplyReservedRuleEngine(
    private val ids: IdGenerator,
    private val rules: LadderRules,
    private val delegate: StageRuleEngine = FakeStageRuleEngine(ids),
) : StageRuleEngine by delegate {
    override fun prepare(
        state: StageState?,
        reservations: List<LadderReservation>,
        clock: Clock,
        weekly: WeeklyPreparationContext,
    ): StartDecision = prepare(state, reservations, clock)

    override fun prepare(
        state: StageState?,
        reservations: List<LadderReservation>,
        clock: Clock,
    ): StartDecision {
        val reserved = reservations.lastOrNull { it.status == LadderReservationStatus.RESERVED }
        if (state == null || reserved == null) return StartDecision(state, reservations, replacement = null)
        val now = clock.now()
        val week = RunCalendar.belongingWeekOf(RunCalendar.localDateOf(now, clock.zoneId()))
        val start = state.currentStageNumber + 1
        val goal = reserved.selectedFirstGoal ?: reserved.recommendedFirstGoal
        val ladderId = replacementLadder(state, reserved, clock).id
        val applied =
            reserved.copy(
                status = LadderReservationStatus.APPLIED,
                appliedLadderId = ladderId,
                startStageNumber = start,
                appliedAt = now,
                appliedWeek = week,
            )
        val newState =
            state.copy(
                currentStageNumber = start,
                reachedAt = now,
                axis = reserved.axis,
                maintenanceGoal = goal,
                challengeGoal = rules.nextStageGoal(reserved.axis, goal, null),
                targetPace = PaceRange(reserved.recommendedPace.fastSecPerKm, reserved.recommendedPace.slowSecPerKm),
                ladderId = ladderId,
                firstStageNumber = start,
                firstStageGoal = goal,
                assessmentId = reserved.measurementId,
            )
        val history =
            LadderReplacementHistory(
                id = ids.newId(),
                userId = state.userId,
                previousLadderId = state.ladderId,
                newLadderId = ladderId,
                reason = LadderReplacementReason.REASSESSMENT,
                referenceRunId = RunFixtures.runId(2),
                goalChangeReservationId = null,
                selectedAt = reserved.selectedAt ?: now,
                appliedAt = now,
                appliedWeek = week,
                previousLastStageNumber = state.currentStageNumber,
                newStartStageNumber = start,
                newAxis = reserved.axis,
                newGoal = goal,
            )
        return StartDecision(newState, reservations.map { if (it.id == reserved.id) applied else it }, history)
    }
}

private fun replacementLadder(
    state: StageState,
    reserved: LadderReservation,
    clock: Clock,
) = LadderCalculator().create(
    source = LadderSource.REASSESSMENT,
    axis = reserved.axis,
    targetDistanceMeters = if (reserved.axis == Axis.RECORD) reserved.recommendedFirstGoal.distanceMeters else null,
    firstGoal = reserved.selectedFirstGoal ?: reserved.recommendedFirstGoal,
    firstPace = reserved.recommendedPace,
    firstStageNumber = state.currentStageNumber + 1,
    basis = LadderBasis(state.userId, ladderReservationId = reserved.id, basisMeasurementId = reserved.measurementId),
    clock = clock,
)
