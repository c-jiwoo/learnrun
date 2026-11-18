package com.learnrun.core.data.stage

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.RepositoryFixtures
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.GoalChangeStatus
import com.learnrun.core.domain.model.GoalChangeValue
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.stage.JourneyEndReason
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageLadder
import com.learnrun.core.domain.stage.model.StageSelection
import com.learnrun.core.fixtures.SampleBundle
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.first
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
import java.time.Duration
import java.time.Instant

/**
 * T133: 스테이지 출발 준비(`prepareStart`)는 목표 변경 여정 적용과 선택 재해석만 한다(FR-003·042, research §8·§9).
 * 재측정 교체 예약을 출발 때 적용하던 흐름은 없앴고, 근거 기록·적용 측정 규칙과 롤백을 실제 Room으로 확인한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StageReplacementStartTest {
    private lateinit var account: TestAccount
    private val clock = FixedClock(Instant.parse("2026-10-19T00:00:00Z"), RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(72)
    private val outbox = OutboxWriter(ids)
    private val owner get() = account.userId.toString()

    @Before
    fun setUp() {
        account = TestAccount.open()
    }

    @After
    fun tearDown() = account.close()

    private fun repository() = StageRepositoryImpl(account.databases, outbox, clock, StageRuleEngineImpl(), ids)

    private fun request() =
        RepositoryFixtures
            .maintenanceStart(RunFixtures.runId(172), clock.now())
            .copy(selection = RunSelection(RunSlotKind.MAINTENANCE))

    private suspend fun seed(scenario: SampleScenario = SampleScenario.STAGE_SECOND_RUN_CHALLENGE_PASS): SampleBundle {
        val sample = SampleRunGenerator.generate(scenario, 72, clock, account.userId)
        account.seedJourneySample(sample, profileRevision = 7, profileUpdatedAt = clock.now().minusSeconds(100))
        return sample
    }

    private suspend fun changeToDistance(sample: SampleBundle) {
        account.db.userProfileDao().upsert(
            sample.profile
                .copy(
                    axis = Axis.DISTANCE,
                    goal = Goal(Axis.DISTANCE, distanceMeters = 10_000.0),
                    targetDistanceMeters = null,
                ).toEntity(7, clock.now().minusSeconds(100)),
        )
    }

    private suspend fun prepared() =
        repository().prepareStart(request()).let {
            assertTrue("Expected prepared stage: $it", it is DomainResult.Success)
            it.getOrNull()!!
        }

    private suspend fun ladderOf(snapshot: RunStartSnapshot): StageLadder =
        account.db
            .stageLadderDao()
            .get(snapshot.ladderId.toString())!!
            .toDomain()

    private suspend fun history() =
        account.db
            .stageDao()
            .observeHistory(owner)
            .first()
            .map { it.toDomain() }

    /** 새 여정 1단계 기록 유지 목표로 출발하고 snapshot이 새 여정과 그 종류를 가리킨다. */
    private suspend fun assertNewJourneySnapshot(
        snapshot: RunStartSnapshot,
        sample: SampleBundle,
    ): StageLadder {
        val ladder = ladderOf(snapshot)
        assertNotEquals(sample.stageState!!.ladderId, ladder.id)
        assertEquals(LadderSource.GOAL_CHANGE, ladder.source)
        assertEquals(1, snapshot.currentStageNumber)
        assertEquals(1, snapshot.selectedStageNumber)
        assertEquals(ladder.firstStageGoal, snapshot.preparedGoalSnapshot!!.goal)
        assertEquals(ladder.journeyId, snapshot.journeyId)
        assertEquals(ladder.kind, snapshot.journeyKind)
        assertEquals(ladder.ruleVersion, snapshot.stageRuleVersion)
        return ladder
    }

    @Test
    fun `프로필이 그대로면 지금 여정의 현재 단계로 출발하고 snapshot에 여정을 채운다`() =
        runTest {
            val sample = seed()
            val state = sample.stageState!!
            val snapshot = prepared()
            assertEquals(state.ladderId, snapshot.ladderId)
            assertEquals(state.currentStageNumber, snapshot.currentStageNumber)
            assertEquals(state.maintenanceGoal, snapshot.preparedGoalSnapshot!!.goal)
            assertEquals(state.journeyId, snapshot.journeyId)
            assertEquals(state.journeyKind, snapshot.journeyKind)
            assertTrue(history().isEmpty())
            assertTrue(account.outbox().isEmpty())
        }

    @Test
    fun `만기 AXIS GOAL 예약은 하나의 목표 변경 여정으로 적용하고 다음 호출에서 다시 만들지 않는다`() =
        runTest {
            val sample = seed()
            val changedAt = clock.now().minusSeconds(7 * 86_400)
            val axis =
                GoalChangeReservation.create(
                    ids.newId(),
                    account.userId,
                    GoalChangeValue.AxisValue(Axis.DURATION),
                    GoalChangeValue.AxisValue(Axis.DISTANCE),
                    changedAt,
                    clock.zoneId(),
                )
            val goal =
                GoalChangeReservation.create(
                    ids.newId(),
                    account.userId,
                    GoalChangeValue.GoalValue(sample.profile.goal!!),
                    GoalChangeValue.GoalValue(Goal(Axis.DISTANCE, distanceMeters = 10_000.0)),
                    changedAt,
                    clock.zoneId(),
                )
            account.db.goalChangeReservationDao().upsertAll(listOf(axis, goal).map { it.toEntity() })
            val snapshot = prepared()
            assertEquals(Axis.DISTANCE, snapshot.axis)
            val ladder = assertNewJourneySnapshot(snapshot, sample)
            // 기존 예약으로 만든 목표 변경은 실제 예약 id를 근거로 남긴다.
            assertEquals(goal.id, ladder.goalChangeReservationId)
            assertNull(ladder.profileChangeId)
            assertTrue(
                account.db
                    .goalChangeReservationDao()
                    .listAll(owner)
                    .all { it.status == GoalChangeStatus.APPLIED },
            )
            assertEquals(1, account.outbox().size)
            val after = account.journeyRows()
            assertEquals(snapshot, prepared())
            assertEquals(after, account.journeyRows())
        }

    @Test
    fun `같은 축의 고정값이나 최종 목표만 바꿔도 새 여정을 만들고 주간 빈도만 바꾸면 그대로 둔다`() =
        runTest {
            val sample = seed()
            val profile = sample.profile
            account.db.userProfileDao().upsert(profile.copy(weeklyFrequency = 4).toEntity(7, clock.now()))
            assertEquals(sample.stageState!!.ladderId, prepared().ladderId)
            assertTrue(history().isEmpty())

            account.db.userProfileDao().upsert(
                profile.copy(goal = Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 6_000.0)).toEntity(7, clock.now()),
            )
            val ladder = assertNewJourneySnapshot(prepared(), sample)
            assertEquals(Axis.DURATION, ladder.axis)
            assertEquals(1_800_000L, ladder.fixedDurationMs)
            assertEquals(6_000.0, ladder.finalTargetDistanceMeters)
            assertEquals(2, ladder.journeyIndex)
        }

    @Test
    fun `직접 축 변경은 최근 통과 기록을 근거로 새 여정을 만들고 이번 주와 과거 run과 프로필 메타데이터를 보존한다`() =
        runTest {
            val sample = seed()
            val runs = sample.runs.associate { it.id to account.db.runDao().getAggregate(it.id.toString()) }
            val guide = account.db.weeklyRunGuideDao().get(owner, sample.stageState!!.belongingWeek)
            val basis = sample.runs.single { it.kind == RunKind.CHALLENGE }
            changeToDistance(sample)
            val snapshot = prepared()
            assertEquals(Axis.DISTANCE, snapshot.axis)
            assertEquals(10_000.0, snapshot.targetDistanceMeters)
            val ladder = assertNewJourneySnapshot(snapshot, sample)
            assertEquals(basis.id, ladder.basisRunId)
            assertEquals(guide, account.db.weeklyRunGuideDao().get(owner, sample.stageState!!.belongingWeek))
            runs.forEach { (id, aggregate) -> assertEquals(aggregate, account.db.runDao().getAggregate(id.toString())) }
            assertNull(account.db.runDao().getAggregate(request().runId.toString()))
            val profile = account.db.userProfileDao().get(owner)!!
            assertEquals(7L, profile.revision)
            assertEquals(clock.now().minusSeconds(100), profile.updatedAt)
            val history = history().single()
            assertEquals(basis.id, history.referenceRunId)
            assertNull(history.goalChangeReservationId)
            assertTrue(history.profileChangeId != null)
            val journeys =
                account.db
                    .journeyDao()
                    .listJourneys(owner)
                    .map { it.toDomain() }
            assertEquals(JourneyEndReason.GOAL_CHANGE, journeys.single { it.id == sample.stageState!!.journeyId }.endReason)
            assertNull(journeys.single { it.id == ladder.journeyId }.endedAt)
            val before = account.outbox()
            assertEquals(snapshot, prepared())
            assertEquals(before, account.outbox())
            assertEquals(1, history().size)
        }

    @Test
    fun `새 여정 아래로 사라진 Lower 선택은 목표 변경 여정과 guide cursor outbox를 모두 롤백한다`() =
        runTest {
            seed()
            changeToDistance(SampleRunGenerator.generate(SampleScenario.STAGE_SECOND_RUN_CHALLENGE_PASS, 72, clock, account.userId))
            clock.advance(Duration.ofDays(7))
            val before = account.journeyRows()
            val result =
                repository().prepareStart(
                    request().copy(selection = RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(5))),
                )
            assertEquals(DomainResult.Failure(DomainError.Validation("SELECTION_STALE")), result)
            assertEquals(before, account.journeyRows())
        }

    @Test
    fun `통과한 도전이 없고 현재 측정 포인터가 없으면 과거 측정으로 대체하지 않고 모두 롤백한다`() =
        runTest {
            val sample = seed(SampleScenario.STAGE_LOWER_SELECTION)
            account.db.stageDao().upsertStage(sample.stageState!!.copy(assessmentId = ids.newId()).toEntity())
            assertMissingBasisRollback(sample)
        }

    @Test
    fun `현재 측정이 무효면 유효한 과거 측정이 있어도 모두 롤백한다`() =
        runTest {
            val sample = seed(SampleScenario.STAGE_LOWER_SELECTION)
            val invalid =
                sample.measurements.single().copy(
                    id = ids.newId(),
                    runId = ids.newId(),
                    valid = false,
                    perceivedExertion = null,
                    invalidReason = "INVALID_MEASUREMENT",
                )
            account.db.stageDao().upsertMeasurements(listOf(invalid.toEntity()))
            account.db.stageDao().upsertStage(sample.stageState!!.copy(assessmentId = invalid.id).toEntity())
            assertMissingBasisRollback(sample)
        }

    @Test
    fun `현재 측정의 run이 없거나 다른 계정이면 근거로 쓰지 않고 모두 롤백한다`() =
        runTest {
            val sample = seed(SampleScenario.STAGE_LOWER_SELECTION)
            val missingRun = sample.measurements.single().copy(id = ids.newId(), runId = ids.newId())
            account.db.stageDao().upsertMeasurements(listOf(missingRun.toEntity()))
            account.db.stageDao().upsertStage(sample.stageState!!.copy(assessmentId = missingRun.id).toEntity())
            assertMissingBasisRollback(sample)

            val reassessed = SampleRunGenerator.generate(SampleScenario.STAGE_LATE_OLD_JOURNEY_PASS, 177, clock, account.userId)
            val measurement = reassessed.measurements.single { it.type == MeasurementType.REASSESSMENT }
            val run = reassessed.runs.single { it.id == measurement.runId }
            account.db.stageDao().upsertMeasurements(listOf(measurement.toEntity()))
            account.db.runDao().upsertAggregate(run.copy(userId = ids.newId()).toAggregate())
            account.db.stageDao().upsertStage(sample.stageState!!.copy(assessmentId = measurement.id).toEntity())
            assertMissingBasisRollback(sample)
        }

    @Test
    fun `유효한 최근 통과 도전은 현재 측정 포인터가 없어도 근거가 되고 측정 포인터를 바꾸지 않는다`() =
        runTest {
            val sample = seed()
            val missingId = ids.newId()
            account.db.stageDao().upsertStage(sample.stageState!!.copy(assessmentId = missingId).toEntity())
            changeToDistance(sample)
            val challenge = sample.runs.single { it.kind == RunKind.CHALLENGE }
            val ladder = assertNewJourneySnapshot(prepared(), sample)
            assertEquals(challenge.id, ladder.basisRunId)
            assertNull(ladder.basisMeasurementId)
            assertEquals(
                missingId,
                account.db
                    .stageDao()
                    .getStage(owner)!!
                    .toDomain()
                    .assessmentId,
            )
            assertEquals(challenge.id, history().single().referenceRunId)
        }

    @Test
    fun `늦게 확정된 과거 도전보다 종료 시각이 최신인 통과 도전을 근거로 쓴다`() =
        runTest {
            val sample = seed()
            val latest = sample.runs.single { it.kind == RunKind.CHALLENGE }
            val earlier = SampleRunGenerator.generate(SampleScenario.STAGE_LATE_OLD_JOURNEY_PASS, 173, clock, account.userId)
            val older =
                earlier.runs
                    .single { it.kind == RunKind.CHALLENGE }
                    .let { it.copy(judgement = latest.judgement.copy(finalizedAt = clock.now())) }
            assertTrue(older.endedAt!!.isBefore(latest.endedAt))
            account.db.runDao().upsertAggregate(older.toAggregate())
            changeToDistance(sample)
            assertEquals(latest.id, ladderOf(prepared()).basisRunId)
            assertEquals(latest.id, history().single().referenceRunId)
        }

    @Test
    fun `동일 종료 시각의 통과 도전은 id 내림차순으로 결정한다`() =
        runTest {
            val sample = seed()
            val first = sample.runs.single { it.kind == RunKind.CHALLENGE }
            val another = SampleRunGenerator.generate(SampleScenario.STAGE_SECOND_RUN_CHALLENGE_PASS, 174, clock, account.userId)
            val offset = Duration.between(another.runs.single { it.kind == RunKind.CHALLENGE }.endedAt, first.endedAt)
            val alignedClock = FixedClock(clock.now().plus(offset), clock.zoneId())
            val other =
                SampleRunGenerator
                    .generate(SampleScenario.STAGE_SECOND_RUN_CHALLENGE_PASS, 174, alignedClock, account.userId)
                    .runs
                    .single { it.kind == RunKind.CHALLENGE }
            assertEquals(first.endedAt, other.endedAt)
            account.db.runDao().upsertAggregate(other.toAggregate())
            val expected = listOf(first, other).maxBy { it.id.toString() }
            changeToDistance(sample)
            prepared()
            assertEquals(expected.id, history().single().referenceRunId)
        }

    @Test
    fun `통과한 도전이 없으면 현재 측정 B가 과거 측정 A보다 우선하는 근거다`() =
        runTest {
            val sample = seed(SampleScenario.STAGE_LOWER_SELECTION)
            assertTrue(sample.runs.none { it.kind == RunKind.CHALLENGE && it.judgement.status.name == "PASSED" })
            val reassessed = SampleRunGenerator.generate(SampleScenario.STAGE_LATE_OLD_JOURNEY_PASS, 175, clock, account.userId)
            val current = reassessed.measurements.single { it.type == MeasurementType.REASSESSMENT }
            val currentRun = reassessed.runs.single { it.id == current.runId }
            val currentReservation = reassessed.ladderReservations.single { it.measurementId == current.id }
            val historical = sample.ladderReservations.single().copy(appliedAt = clock.now().minusSeconds(1))
            assertEquals(LadderReservationStatus.APPLIED, currentReservation.status)
            assertTrue(historical.appliedAt!!.isAfter(currentReservation.appliedAt))
            account.db.stageDao().upsertMeasurements(listOf(current.toEntity()))
            account.db.runDao().upsertAggregate(currentRun.toAggregate())
            account.db.stageDao().upsertReservations(listOf(historical.toEntity(), currentReservation.toEntity()))
            account.db.stageDao().upsertStage(sample.stageState!!.copy(assessmentId = current.id).toEntity())
            changeToDistance(sample)
            val ladder = assertNewJourneySnapshot(prepared(), sample)
            assertEquals(current.id, ladder.basisMeasurementId)
            assertEquals(currentRun.id, ladder.basisRunId)
            assertEquals(
                current.id,
                account.db
                    .stageDao()
                    .getStage(owner)!!
                    .toDomain()
                    .assessmentId,
            )
            val history = history().single()
            assertEquals(currentRun.id, history.referenceRunId)
            assertEquals(current.id, history.referenceMeasurementId)
        }

    @Test
    fun `만기 빈도 예약은 여정을 바꾸지 않고 프로필 메타데이터를 보존하며 foundation에만 올린다`() =
        runTest {
            val sample = seed()
            val change =
                GoalChangeReservation.create(
                    ids.newId(),
                    account.userId,
                    GoalChangeValue.WeeklyFrequency(3),
                    GoalChangeValue.WeeklyFrequency(4),
                    clock.now().minusSeconds(7 * 86_400),
                    clock.zoneId(),
                )
            account.db.goalChangeReservationDao().upsert(change.toEntity())
            assertEquals(sample.stageState!!.ladderId, prepared().ladderId)
            val profile = account.db.userProfileDao().get(owner)!!
            assertEquals(4, profile.weeklyFrequency)
            assertEquals(7L, profile.revision)
            assertEquals(
                GoalChangeStatus.APPLIED,
                account.db
                    .goalChangeReservationDao()
                    .get(change.id.toString())!!
                    .status,
            )
            assertEquals(
                3,
                account.db
                    .weeklyRunGuideDao()
                    .get(owner, sample.stageState!!.belongingWeek)!!
                    .guide.weeklyFrequency,
            )
            assertEquals(1, account.outbox().size)
            assertTrue(
                account
                    .outbox()
                    .single()
                    .payload
                    .contains("APPLIED"),
            )
            assertTrue(history().isEmpty())
            val before = account.outbox()
            prepared()
            assertEquals(before, account.outbox())
        }

    @Test
    fun `남은 재측정 교체 예약은 출발 때 적용하지 않고 취소로 정리한다`() =
        runTest {
            val sample = seed()
            val reserved =
                sample.ladderReservations.single().copy(
                    id = ids.newId(),
                    status = LadderReservationStatus.RESERVED,
                    appliedLadderId = null,
                    startStageNumber = null,
                    appliedAt = null,
                    appliedWeek = null,
                    appliedJourneyId = null,
                    // 1.6.0 전 앱이 남긴 행이라 여정 종류가 없다.
                    journeyKind = null,
                    boundary = com.learnrun.core.domain.model.stage.ReservationBoundary.NEXT_STAGE_RUN,
                )
            account.db.stageDao().upsertReservations(listOf(reserved.toEntity()))
            val snapshot = prepared()
            assertEquals(sample.stageState!!.ladderId, snapshot.ladderId)
            assertEquals(sample.stageState!!.currentStageNumber, snapshot.currentStageNumber)
            assertEquals(
                LadderReservationStatus.CANCELLED,
                account.db
                    .stageDao()
                    .getReservation(reserved.id.toString())!!
                    .toDomain()
                    .status,
            )
            assertEquals(
                1,
                account.db
                    .stageLadderDao()
                    .list(owner)
                    .size,
            )
            assertTrue(history().isEmpty())
        }

    private suspend fun assertMissingBasisRollback(sample: SampleBundle) {
        changeToDistance(sample)
        clock.advance(Duration.ofDays(7))
        val before = account.journeyRows()
        assertEquals(
            DomainResult.Failure(DomainError.Validation("STAGE_PREPARATION_MISSING_APPLIED_MEASUREMENT")),
            repository().prepareStart(request()),
        )
        assertEquals(before, account.journeyRows())
    }
}
