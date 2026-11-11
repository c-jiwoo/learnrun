package com.learnrun.core.data.stage

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.repository.ProfileRepositoryImpl
import com.learnrun.core.data.repository.RepositoryFixtures
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.FixedTimeDistanceMeasurement
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.JourneyEndReason
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.JourneyStartBasis
import com.learnrun.core.domain.model.stage.LadderReplacementReason
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.stage.DefaultJourneyRules
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.NextGoalInput
import com.learnrun.core.domain.stage.NextJourneyRepository
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.fixtures.SampleBundle
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant

/**
 * T155: 다음 목표 정하기(FR-034·039·040, US6-5·6·7, stage-interfaces §2).
 * 시간 고정 30분·최종 5km 늘리기 여정의 마지막 단계를 고정 시간 안 5.08km로 깬 계정에서 시작한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StartNextJourneyTest {
    private lateinit var account: TestAccount
    private lateinit var sample: SampleBundle
    private lateinit var cleared: RunRecord
    private val clock = FixedClock(Instant.parse("2026-10-19T00:00:00Z"), RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(155)
    private val outbox = OutboxWriter(ids)
    private val calculator = LadderCalculator()
    private val rules = DefaultJourneyRules()
    private val owner get() = account.userId.toString()
    private val thirtyMinutes = Goal(Axis.DURATION, durationMs = 1_800_000)

    @Before
    fun setUp() {
        account = TestAccount.open()
    }

    @After
    fun tearDown() = account.close()

    private fun repository(): StageRepositoryImpl =
        StageRepositoryImpl(
            account.databases,
            outbox,
            clock,
            StageRuleEngineImpl(),
            ids,
            profiles = ProfileRepositoryImpl(account.databases, outbox, clock, ids),
        )

    private val next: NextJourneyRepository get() = repository()

    private fun input(finalDistance: Double?) =
        NextGoalInput(Axis.DURATION, thirtyMinutes, finalDistance?.let { Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = it) })

    /** 마지막 단계를 [clearedDistance]로 깬 계정. [awaiting]이 false면 마지막 바로 앞 단계에 둔다. */
    private suspend fun seedCleared(
        clearedDistance: Double = 5_080.0,
        awaiting: Boolean = true,
    ) {
        sample = SampleRunGenerator.generate(SampleScenario.STAGE_SECOND_RUN_CHALLENGE_PASS, 155, clock, account.userId)
        val ladder = sample.stageLadders.single()
        assertEquals(JourneyKind.EXTEND, ladder.kind)
        val top = ladder.maxStageNumber
        val topStep = requireNotNull(calculator.stepAt(ladder, top))
        val challenge = sample.runs.single { it.kind == RunKind.CHALLENGE }
        val endedAt = requireNotNull(challenge.tracking.endedAt)
        cleared =
            challenge.copy(
                goalSnapshot = challenge.goalSnapshot.copy(goal = topStep.maintenanceGoal, stageNumber = top),
                start =
                    challenge.start.copy(
                        currentStageNumber = top - 1,
                        selectedStageNumber = top - 1,
                        challengeStageNumber = top,
                        challengeGoal = topStep.maintenanceGoal,
                        targetPace = topStep.paceRange,
                    ),
                tracking =
                    challenge.tracking.copy(
                        movingMs = maxOf(challenge.tracking.movingMs, 1_800_000),
                        distanceMeters = maxOf(challenge.tracking.distanceMeters, clearedDistance + 100.0),
                    ),
                report =
                    requireNotNull(challenge.report).copy(
                        passed = true,
                        fixedTimeDistanceMeasurement =
                            FixedTimeDistanceMeasurement(challenge.id, 1_800_000, clearedDistance, endedAt, endedAt, "009-1"),
                    ),
                judgement = Judgement(JudgementStatus.PASSED, endedAt, promotionApplied = true, stageRunRecognized = true),
            )
        assertTrue("${cleared.validate()}", cleared.validate() is DomainResult.Success)
        val stage = if (awaiting) top else top - 1
        val step = requireNotNull(calculator.stepAt(ladder, stage))
        val state =
            requireNotNull(sample.stageState).copy(
                currentStageNumber = stage,
                maintenanceGoal = step.maintenanceGoal,
                challengeGoal = step.challengeGoal,
                targetPace = step.paceRange,
            )
        sample = sample.copy(runs = sample.runs.map { if (it.id == cleared.id) cleared else it }, stageState = state)
        account.seedJourneySample(sample)
    }

    @Test
    fun `늘리기 여정을 끝냈으면 기본 입력은 지금 고정값이고 최종 목표는 비운다`() =
        runTest {
            seedCleared()
            assertEquals(DomainResult.Success(input(null)), next.defaultNextGoal())
        }

    @Test
    fun `버티기 여정을 끝냈으면 기본 입력은 프로필 고정값의 늘리기다`() =
        runTest {
            val hold = SampleRunGenerator.generate(SampleScenario.STAGE_FIRST_JOURNEY_HOLD, 155, clock, account.userId)
            val ladder = hold.stageLadders.single()
            assertEquals(JourneyKind.HOLD, ladder.kind)
            val top = requireNotNull(calculator.stepAt(ladder, ladder.maxStageNumber))
            account.seedJourneySample(
                hold,
                state =
                    requireNotNull(hold.stageState).copy(
                        currentStageNumber = top.stageNumber,
                        maintenanceGoal = top.maintenanceGoal,
                        challengeGoal = null,
                        targetPace = top.paceRange,
                    ),
            )
            assertEquals(Goal(Axis.DURATION, durationMs = 1_800_000), hold.profile.goal)
            assertEquals(DomainResult.Success(NextGoalInput(Axis.DURATION, thirtyMinutes, null)), next.defaultNextGoal())
        }

    @Test
    fun `30분 여정 마지막 단계를 5_08km로 깨고 최종 목표 6km면 2번째 여정 1단계는 5_08km다`() =
        runTest {
            seedCleared()
            val preview = next.previewNextJourney(input(6_000.0)).getOrNull()!!
            assertEquals(JourneyKind.EXTEND, preview.kind)
            assertEquals(Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 5_080.0), preview.firstStageGoal)
            assertEquals(Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 6_000.0), preview.journeyGoal)
            assertFalse(preview.intermediateGoal)
            assertEquals(rules.nextJourney(sample.stageLadders.single(), cleared, input(6_000.0).target()), preview)
        }

    @Test
    fun `다시 잰 측정을 주면 측정 규칙으로 1단계를 정한다`() =
        runTest {
            seedCleared()
            val measurement = sample.measurements.single { it.id == sample.stageState!!.assessmentId }
            val withMeasurement = input(6_000.0).copy(measurementId = measurement.id)
            val preview = next.previewNextJourney(withMeasurement).getOrNull()!!
            assertEquals(rules.firstJourney(measurement, withMeasurement.target()), preview)
            assertTrue(preview.firstStageGoal.distanceMeters!! < 5_080.0)
        }

    @Test
    fun `30단계로 최종 목표에 못 닿으면 중간 목표 후보와 가장 큰 기본 선택을 낸다`() =
        runTest {
            seedCleared()
            val preview = next.previewNextJourney(input(10_000.0)).getOrNull()!!
            assertTrue(preview.intermediateGoal)
            assertTrue(preview.intermediateOptions.isNotEmpty())
            assertEquals(preview.intermediateOptions.last(), preview.defaultIntermediate)
            assertEquals(preview.defaultIntermediate, preview.journeyGoal)
        }

    @Test
    fun `다음 목표 대기가 아니면 미리보기와 시작 모두 NOT_AWAITING_NEXT_GOAL이고 아무것도 저장하지 않는다`() =
        runTest {
            seedCleared(awaiting = false)
            val failure = DomainResult.Failure(DomainError.Validation("NOT_AWAITING_NEXT_GOAL"))
            val before = account.journeyRows()
            assertEquals(failure, next.defaultNextGoal())
            assertEquals(failure, next.previewNextJourney(input(6_000.0)))
            assertEquals(failure, next.startNextJourney(input(6_000.0)))
            assertEquals(before, account.journeyRows())
        }

    @Test
    fun `시작은 Journey 종료와 생성 여정 StageState NEXT_JOURNEY 이력 바뀐 프로필을 한 트랜잭션에 저장한다`() =
        runTest {
            seedCleared()
            val old = requireNotNull(sample.stageState)
            val oldLadder = sample.stageLadders.single()
            val oldJourney = sample.journeys.single()
            val runsBefore = sample.runs.associate { it.id to account.db.runDao().getAggregate(it.id.toString()) }
            val preview = next.previewNextJourney(input(6_000.0)).getOrNull()!!

            // 프로필 저장까지 포함해 outbox를 쓰지 못하면 아무것도 남기지 않는다.
            val before = account.journeyRows()
            account.failOn("outbox")
            assertTrue(next.startNextJourney(input(6_000.0), preview.journeyGoal) is DomainResult.Failure)
            assertEquals(before, account.journeyRows())
            account.clearFailures("outbox")

            assertEquals(DomainResult.Success(Unit), next.startNextJourney(input(6_000.0), preview.journeyGoal))
            val now = clock.now()
            val state =
                account.db
                    .stageDao()
                    .getStage(owner)!!
                    .toDomain()
            val ladder =
                account.db
                    .stageLadderDao()
                    .get(state.ladderId.toString())!!
                    .toDomain()
            assertEquals(LadderSource.NEXT_JOURNEY, ladder.source)
            assertEquals(2, ladder.journeyIndex)
            assertEquals(oldLadder.id, ladder.previousLadderId)
            assertEquals(cleared.id, ladder.basisRunId)
            assertEquals(preview.firstStageGoal, ladder.firstStageGoal)
            assertEquals(preview.maxStageNumber, ladder.maxStageNumber)
            val step = requireNotNull(calculator.stepAt(ladder, 1))
            assertEquals(
                old.copy(
                    currentStageNumber = 1,
                    reachedAt = now,
                    maintenanceGoal = step.maintenanceGoal,
                    challengeGoal = step.challengeGoal,
                    targetPace = step.paceRange,
                    ladderId = ladder.id,
                    firstStageGoal = ladder.firstStageGoal,
                    journeyId = ladder.journeyId,
                    journeyKind = ladder.kind,
                ),
                state,
            )

            val journeys =
                account.db
                    .journeyDao()
                    .listJourneys(owner)
                    .map { it.toDomain() }
            assertEquals(
                oldJourney.copy(endedAt = now, endReason = JourneyEndReason.NEXT_JOURNEY),
                journeys.single { it.id == oldJourney.id },
            )
            val journey = journeys.single { it.id == ladder.journeyId }
            assertEquals(JourneyStartBasis.PREVIOUS_JOURNEY, journey.startBasis)
            assertEquals(oldJourney.id, journey.startBasisId)
            assertNull(journey.endedAt)

            val history =
                account.db
                    .stageDao()
                    .observeHistory(owner)
                    .first()
                    .single()
                    .toDomain()
            assertEquals(LadderReplacementReason.NEXT_JOURNEY, history.reason)
            assertEquals(cleared.id, history.referenceRunId)
            assertEquals(oldJourney.id, history.previousJourneyId)
            assertEquals(journey.id, history.newJourneyId)
            assertEquals(oldLadder.maxStageNumber, history.previousLastStageNumber)
            assertEquals(1, history.newStartStageNumber)
            assertEquals(ladder.profileChangeId, history.profileChangeId)

            // 바뀐 최종 목표는 002 프로필에도 저장한다.
            val profile =
                account.db
                    .userProfileDao()
                    .get(owner)!!
                    .toDomain()
            assertEquals(Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 6_000.0), profile.goal)
            assertTrue(account.outbox().any { it.kind == OutboxKind.FOUNDATION && it.payload.contains(journey.id.toString()) })

            // 1번째 여정 기록·판정·사다리는 그대로다.
            assertEquals(
                oldLadder,
                account.db
                    .stageLadderDao()
                    .get(oldLadder.id.toString())!!
                    .toDomain(),
            )
            runsBefore.forEach { (id, aggregate) -> assertEquals(aggregate, account.db.runDao().getAggregate(id.toString())) }

            // 프로필과 새 여정이 같아 다음 출발 준비는 목표 변경 여정을 만들지 않는다.
            clock.advance(Duration.ofMinutes(1))
            val snapshot =
                repository()
                    .prepareStart(
                        RepositoryFixtures
                            .maintenanceStart(RunFixtures.runId(155), clock.now())
                            .copy(selection = RunSelection(RunSlotKind.MAINTENANCE)),
                    ).getOrNull()!!
            assertEquals(ladder.id, snapshot.ladderId)
            assertEquals(
                1,
                account.db
                    .stageDao()
                    .observeHistory(owner)
                    .first()
                    .size,
            )

            // 이미 시작했으면 다시 시작할 수 없다.
            assertEquals(
                DomainResult.Failure(DomainError.Validation("NOT_AWAITING_NEXT_GOAL")),
                next.startNextJourney(input(6_000.0), preview.journeyGoal),
            )
        }

    @Test
    fun `프로필 저장이 실패하면 이미 쓴 프로필까지 되돌리고 사다리 여정 StageState 이력을 저장하지 않는다`() =
        runTest {
            seedCleared()
            val preview = next.previewNextJourney(input(6_000.0)).getOrNull()!!
            val stateBefore = account.db.stageDao().getStage(owner)
            val laddersBefore = account.db.stageLadderDao().list(owner)
            val historyBefore =
                account.db
                    .stageDao()
                    .observeHistory(owner)
                    .first()
            val profileBefore = account.db.userProfileDao().get(owner)
            val journeysBefore = account.journeyRows()
            val outboxBefore = account.outbox()
            // 실제 프로필 저장소로 같은 트랜잭션에 프로필을 쓴 뒤 실패를 돌려준다. 이미 쓴 프로필도 되돌려져야 한다.
            val real = ProfileRepositoryImpl(account.databases, outbox, clock, ids)
            val failing =
                object : ProfileRepository by real {
                    override suspend fun patch(patch: ProfilePatch): DomainResult<UserProfile> {
                        real.patch(patch)
                        return DomainResult.Failure(DomainError.Unavailable())
                    }
                }
            val repository = StageRepositoryImpl(account.databases, outbox, clock, StageRuleEngineImpl(), ids, profiles = failing)

            assertEquals(
                DomainResult.Failure(DomainError.Unavailable()),
                repository.startNextJourney(input(6_000.0), preview.journeyGoal),
            )
            assertEquals(stateBefore, account.db.stageDao().getStage(owner))
            assertEquals(laddersBefore, account.db.stageLadderDao().list(owner))
            assertEquals(
                historyBefore,
                account.db
                    .stageDao()
                    .observeHistory(owner)
                    .first(),
            )
            assertEquals(profileBefore, account.db.userProfileDao().get(owner))
            assertEquals(journeysBefore, account.journeyRows())
            assertEquals(outboxBefore, account.outbox())
        }

    @Test
    fun `중간 목표 후보로 여정을 만들면 그 값이 최종 목표가 된다`() =
        runTest {
            seedCleared()
            val preview = next.previewNextJourney(input(10_000.0)).getOrNull()!!
            // 늘리기·줄이기 후보는 하나다(2026-11-09, 004 FR-010).
            val chosen = preview.intermediateOptions.single()
            assertEquals(DomainResult.Success(Unit), next.startNextJourney(input(10_000.0), chosen))
            val state =
                account.db
                    .stageDao()
                    .getStage(owner)!!
                    .toDomain()
            val ladder =
                account.db
                    .stageLadderDao()
                    .get(state.ladderId.toString())!!
                    .toDomain()
            assertEquals(chosen, ladder.journeyGoal)
            // 고른 값이 곧 최종 목표라 중간 목표가 아니다(목표 하나로 합치기, 002 FR-029).
            assertEquals(false, ladder.intermediateGoal)
            assertEquals(chosen.distanceMeters, ladder.finalTargetDistanceMeters)
        }
}
