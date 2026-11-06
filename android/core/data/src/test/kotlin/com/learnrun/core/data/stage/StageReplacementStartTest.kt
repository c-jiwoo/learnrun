package com.learnrun.core.data.stage

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.RepositoryFixtures
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.stage.room.toEntity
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
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant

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
        account.db.userProfileDao().upsert(sample.profile.toEntity(7, clock.now().minusSeconds(100)))
        account.db.stageDao().upsertMeasurements(sample.measurements.map { it.toEntity() })
        account.db.stageDao().upsertReservations(sample.ladderReservations.map { it.toEntity() })
        sample.runs.forEach { account.db.runDao().upsertAggregate(it.toAggregate()) }
        sample.stageLadders.forEach { account.db.stageLadderDao().insert(it.toEntity()) }
        sample.weeklyRunGuides.forEach { account.db.weeklyRunGuideDao().merge(it.toEntity()) }
        account.db.stageDao().upsertStage(sample.stageState!!.toEntity())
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

    @Test
    fun `만기 AXIS GOAL 예약은 하나의 목표 변경으로 적용하고 다음 호출에서도 기존 근거를 복원한다`() =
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
            assertEquals(sample.stageState!!.currentStageNumber + 1, snapshot.currentStageNumber)
            assertTrue(
                account.db
                    .goalChangeReservationDao()
                    .listAll(owner)
                    .all { it.status == GoalChangeStatus.APPLIED },
            )
            assertEquals(1, account.outbox().size)
            val ladder = account.db.stageLadderDao().get(snapshot.ladderId.toString())!!
            // 이전 저장 형식은 appliedProfileGoal이 없어도 실제 APPLIED 예약으로 근거를 복원한다.
            account.db.openHelper.writableDatabase.execSQL(
                "UPDATE stage_ladders SET applied_profile_axis = NULL, applied_profile_target_distance_meters = NULL, " +
                    "applied_profile_goal_axis = NULL, applied_profile_goal_duration_ms = NULL, " +
                    "applied_profile_goal_distance_meters = NULL, applied_profile_goal_target_time_ms = NULL " +
                    "WHERE id = ?",
                arrayOf(ladder.id),
            )
            val before = account.outbox()
            assertEquals(snapshot, prepared())
            assertEquals(before, account.outbox())
        }

    @Test
    fun `같은 축의 목표 값 변경도 즉시 적용하고 단계 목표를 장기 목표로 오인하지 않는다`() =
        runTest {
            val sample = seed()
            account.db.userProfileDao().upsert(
                sample.profile.copy(goal = Goal(Axis.DURATION, durationMs = 5_400_000)).toEntity(7, clock.now()),
            )
            val snapshot = prepared()
            val basis = sample.runs.single { it.kind == RunKind.CHALLENGE }
            assertEquals(Goal(Axis.DURATION, durationMs = basis.tracking.movingMs), snapshot.preparedGoalSnapshot!!.goal)
            assertEquals(sample.stageState!!.currentStageNumber + 1, snapshot.currentStageNumber)
        }

    @Test
    fun `적용 목표를 모르는 호환 복원 사다리는 명시적으로 실패하고 아무것도 저장하지 않는다`() =
        runTest {
            val sample = seed()
            assertNull(sample.stageLadders.single().appliedProfileGoal)
            account.db.openHelper.writableDatabase.execSQL(
                "DELETE FROM ladder_reservations WHERE id = ?",
                arrayOf(
                    sample.stageLadders
                        .single()
                        .ladderReservationId
                        .toString(),
                ),
            )
            val before = rows()
            assertEquals(
                DomainResult.Failure(DomainError.Validation("STAGE_PREPARATION_MISSING_APPLIED_PROFILE_GOAL")),
                repository().prepareStart(request()),
            )
            assertEquals(before, rows())
        }

    @Test
    fun `근거 없는 같은 축 직접 목표 변경은 롤백하고 원본 적용 예약 복원 후 한 번만 반영한다`() =
        runTest {
            val sample = seed()
            val ladder = sample.stageLadders.single()
            val origin = sample.ladderReservations.single()
            assertNull(ladder.appliedProfileGoal)
            assertEquals(ladder.ladderReservationId, origin.id)
            assertEquals(ladder.id, origin.appliedLadderId)
            assertEquals(LadderReservationStatus.APPLIED, origin.status)
            assertTrue(ladder.firstStageGoal != origin.goal)
            account.db.openHelper.writableDatabase.execSQL(
                "DELETE FROM ladder_reservations WHERE id = ?",
                arrayOf(origin.id.toString()),
            )
            val edited = sample.profile.copy(goal = Goal(Axis.DURATION, durationMs = 5_400_000))
            assertTrue(origin.goal != edited.goal)
            account.db.userProfileDao().upsert(edited.toEntity(7, clock.now()))
            assertTrue(
                account.db
                    .goalChangeReservationDao()
                    .listAll(owner)
                    .isEmpty(),
            )
            clock.advance(Duration.ofDays(7))
            val before = rows()
            assertEquals(
                DomainResult.Failure(DomainError.Validation("STAGE_PREPARATION_MISSING_APPLIED_PROFILE_GOAL")),
                repository().prepareStart(request()),
            )
            assertEquals(before, rows())
            assertEquals(
                edited,
                account.db
                    .userProfileDao()
                    .get(owner)!!
                    .toDomain(),
            )

            account.db.stageDao().upsertReservations(listOf(origin.toEntity()))
            val snapshot = prepared()
            val basis = sample.runs.single { it.kind == RunKind.CHALLENGE }
            assertEquals(sample.stageState!!.currentStageNumber + 1, snapshot.currentStageNumber)
            assertEquals(Goal(Axis.DURATION, durationMs = basis.tracking.movingMs), snapshot.preparedGoalSnapshot!!.goal)
            val replacement =
                account.db
                    .stageLadderDao()
                    .get(snapshot.ladderId.toString())!!
                    .toDomain()
            assertEquals(edited.goal, replacement.appliedProfileGoal!!.goal)
            assertEquals(
                ladder,
                account.db
                    .stageLadderDao()
                    .get(ladder.id.toString())!!
                    .toDomain(),
            )
            val history =
                account.db
                    .stageDao()
                    .observeHistory(owner)
                    .first()
                    .single()
                    .toDomain()
            assertEquals(ladder.id, history.previousLadderId)
            assertEquals(snapshot.ladderId, history.newLadderId)
            assertEquals(basis.id, history.referenceRunId)
            assertNull(history.goalChangeReservationId)
            assertTrue(history.profileChangeId != null)
            assertEquals(1, account.outbox().size)
            val after = rows()
            repeat(2) { assertEquals(snapshot, prepared()) }
            assertEquals(after, rows())
        }

    @Test
    fun `원본 적용 예약이 있는 null 스냅샷은 온보딩 이력 없이 기존 목표를 복원한다`() =
        runTest {
            val sample = seed()
            val ladder = sample.stageLadders.single()
            assertNull(ladder.appliedProfileGoal)
            assertTrue(ladder.firstStageGoal != sample.profile.goal)
            assertNull(account.db.onboardingProgressDao().get(owner))
            val snapshot = prepared()
            assertEquals(ladder.id, snapshot.ladderId)
            assertEquals(sample.stageState!!.currentStageNumber, snapshot.currentStageNumber)
            assertEquals(sample.stageState!!.maintenanceGoal, snapshot.preparedGoalSnapshot!!.goal)
            assertTrue(
                account.db
                    .stageDao()
                    .observeHistory(owner)
                    .first()
                    .isEmpty(),
            )
            assertTrue(account.outbox().isEmpty())
        }

    @Test
    fun `유효한 기존 null 목표는 목표 미확인 상태와 다르게 비교한다`() =
        runTest {
            val sample = seed()
            val origin = sample.ladderReservations.single().copy(goal = null)
            account.db.stageDao().upsertReservations(listOf(origin.toEntity()))
            val snapshot = prepared()
            assertEquals(sample.stageState!!.currentStageNumber + 1, snapshot.currentStageNumber)
        }

    @Test
    fun `현재 측정 포인터가 없으면 과거 APPLIED 측정으로 대체하지 않고 모두 롤백한다`() =
        runTest {
            val sample = seed(SampleScenario.STAGE_WEEK_3X_FRESH)
            account.db.stageDao().upsertStage(sample.stageState!!.copy(assessmentId = ids.newId()).toEntity())
            assertMissingBasisRollback(sample, "MISSING_APPLIED_MEASUREMENT")
        }

    @Test
    fun `현재 측정이 무효면 유효한 과거 APPLIED 측정이 있어도 모두 롤백한다`() =
        runTest {
            val sample = seed(SampleScenario.STAGE_WEEK_3X_FRESH)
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
            assertMissingBasisRollback(sample, "MISSING_APPLIED_MEASUREMENT")
        }

    @Test
    fun `현재 측정의 run이 없으면 과거 APPLIED 측정 run으로 대체하지 않고 모두 롤백한다`() =
        runTest {
            val sample = seed(SampleScenario.STAGE_WEEK_3X_FRESH)
            val missingRun = sample.measurements.single().copy(id = ids.newId(), runId = ids.newId())
            account.db.stageDao().upsertMeasurements(listOf(missingRun.toEntity()))
            account.db.stageDao().upsertStage(sample.stageState!!.copy(assessmentId = missingRun.id).toEntity())
            assertMissingBasisRollback(sample, "MISSING_BASIS_RUN")
        }

    @Test
    fun `현재 측정 run이 다른 계정이면 과거 APPLIED 측정으로 대체하지 않고 모두 롤백한다`() =
        runTest {
            val sample = seed(SampleScenario.STAGE_WEEK_3X_FRESH)
            val reassessed = SampleRunGenerator.generate(SampleScenario.STAGE_LATE_OLD_LADDER_PASS, 177, clock, account.userId)
            val measurement = reassessed.measurements.single { it.type == MeasurementType.REASSESSMENT }
            val run = reassessed.runs.single { it.id == measurement.runId }
            account.db.stageDao().upsertMeasurements(listOf(measurement.toEntity()))
            account.db.runDao().upsertAggregate(run.copy(userId = ids.newId()).toAggregate())
            account.db.stageDao().upsertStage(sample.stageState!!.copy(assessmentId = measurement.id).toEntity())
            assertMissingBasisRollback(sample, "MISSING_BASIS_RUN")
        }

    @Test
    fun `유효한 최근 통과 도전은 현재 측정 포인터가 없어도 독립적인 목표 근거가 된다`() =
        runTest {
            val sample = seed()
            val missingId = ids.newId()
            account.db.stageDao().upsertStage(sample.stageState!!.copy(assessmentId = missingId).toEntity())
            changeToDistance(sample)
            val challenge = sample.runs.single { it.kind == RunKind.CHALLENGE }
            val snapshot = prepared()
            assertEquals(challenge.tracking.distanceMeters, snapshot.preparedGoalSnapshot!!.goal!!.distanceMeters)
            assertEquals(
                missingId,
                account.db
                    .stageDao()
                    .getStage(owner)!!
                    .toDomain()
                    .assessmentId,
            )
            assertEquals(
                challenge.id,
                account.db
                    .stageDao()
                    .observeHistory(owner)
                    .first()
                    .single()
                    .toDomain()
                    .referenceRunId,
            )
        }

    @Test
    fun `직접 축 변경은 최근 통과 실제 거리로 새 사다리를 만들고 이번 주와 과거 run을 보존한다`() =
        runTest {
            val sample = seed()
            val runs = sample.runs.associate { it.id to account.db.runDao().getAggregate(it.id.toString()) }
            val guide = account.db.weeklyRunGuideDao().get(owner, sample.stageState!!.belongingWeek)
            val basis = sample.runs.single { it.kind == RunKind.CHALLENGE }
            changeToDistance(sample)
            val snapshot = prepared()
            assertEquals(Axis.DISTANCE, snapshot.axis)
            assertEquals(sample.stageState!!.currentStageNumber + 1, snapshot.currentStageNumber)
            assertEquals(Goal(Axis.DISTANCE, distanceMeters = basis.tracking.distanceMeters), snapshot.preparedGoalSnapshot!!.goal)
            assertEquals(guide, account.db.weeklyRunGuideDao().get(owner, sample.stageState!!.belongingWeek))
            runs.forEach { (id, aggregate) -> assertEquals(aggregate, account.db.runDao().getAggregate(id.toString())) }
            assertNull(account.db.runDao().getAggregate(request().runId.toString()))
            val profile = account.db.userProfileDao().get(owner)!!
            assertEquals(7L, profile.revision)
            assertEquals(clock.now().minusSeconds(100), profile.updatedAt)
            val history =
                account.db
                    .stageDao()
                    .observeHistory(owner)
                    .first()
                    .single()
                    .toDomain()
            assertEquals(basis.id, history.referenceRunId)
            assertNull(history.goalChangeReservationId)
            assertTrue(history.profileChangeId != null)
            val before = account.outbox()
            assertEquals(snapshot, prepared())
            assertEquals(before, account.outbox())
            assertEquals(
                1,
                account.db
                    .stageDao()
                    .observeHistory(owner)
                    .first()
                    .size,
            )
        }

    @Test
    fun `새 사다리 아래 Lower는 목표 변경과 guide cursor outbox를 모두 롤백한다`() =
        runTest {
            val sample = seed()
            changeToDistance(sample)
            clock.advance(Duration.ofDays(7))
            val before = account.db.stageDao().getStage(owner)
            val result =
                repository().prepareStart(
                    request().copy(selection = RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(5))),
                )
            assertEquals(DomainResult.Failure(DomainError.Validation("SELECTION_STALE")), result)
            assertEquals(before, account.db.stageDao().getStage(owner))
            assertEquals(
                sample.stageLadders.size,
                account.db
                    .stageLadderDao()
                    .list(owner)
                    .size,
            )
            assertTrue(
                account.db
                    .stageDao()
                    .observeHistory(owner)
                    .first()
                    .isEmpty(),
            )
            assertNull(account.db.weeklyRunGuideDao().get(owner, sample.stageState!!.belongingWeek.plusWeeks(1)))
            assertNull(account.db.stageRuleCursorDao().get(owner))
            assertTrue(account.outbox().isEmpty())
        }

    @Test
    fun `늦게 확정된 과거 도전보다 종료 시각이 최신인 통과 도전을 근거로 쓴다`() =
        runTest {
            val sample = seed()
            val latest = sample.runs.single { it.kind == RunKind.CHALLENGE }
            val earlier = SampleRunGenerator.generate(SampleScenario.STAGE_LATE_OLD_LADDER_PASS, 173, clock, account.userId)
            val older =
                earlier.runs
                    .single { it.kind == RunKind.CHALLENGE }
                    .let { it.copy(judgement = latest.judgement.copy(finalizedAt = clock.now())) }
            assertTrue(older.endedAt!!.isBefore(latest.endedAt))
            account.db.runDao().upsertAggregate(older.toAggregate())
            changeToDistance(sample)
            assertEquals(latest.tracking.distanceMeters, prepared().preparedGoalSnapshot!!.goal!!.distanceMeters)
            assertEquals(
                latest.id,
                account.db
                    .stageDao()
                    .observeHistory(owner)
                    .first()
                    .single()
                    .toDomain()
                    .referenceRunId,
            )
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
            assertEquals(
                expected.id,
                account.db
                    .runDao()
                    .latestPassedChallenge(owner, clock.now())!!
                    .toDomain()
                    .id,
            )
            changeToDistance(sample)
            prepared()
            assertEquals(
                expected.id,
                account.db
                    .stageDao()
                    .observeHistory(owner)
                    .first()
                    .single()
                    .toDomain()
                    .referenceRunId,
            )
        }

    @Test
    fun `현재 측정 B는 적용 시각이 더 늦게 정렬되는 과거 APPLIED 측정 A보다 우선한다`() =
        runTest {
            val sample = seed(SampleScenario.STAGE_WEEK_3X_FRESH)
            val reassessed = SampleRunGenerator.generate(SampleScenario.STAGE_LATE_OLD_LADDER_PASS, 175, clock, account.userId)
            val current = reassessed.measurements.single { it.type == MeasurementType.REASSESSMENT }
            val currentRun = reassessed.runs.single { it.id == current.runId }
            val currentReservation = reassessed.ladderReservations.single { it.measurementId == current.id }
            val historical = sample.ladderReservations.single().copy(appliedAt = clock.now().minusSeconds(1))
            assertEquals(LadderReservationStatus.APPLIED, currentReservation.status)
            assertEquals(LadderReservationStatus.APPLIED, historical.status)
            assertTrue(historical.appliedAt!!.isAfter(currentReservation.appliedAt))
            assertTrue(
                sample.runs
                    .single { it.id == sample.measurements.single().runId }
                    .tracking.distanceMeters !=
                    currentRun.tracking.distanceMeters,
            )
            account.db.stageDao().upsertMeasurements(listOf(current.toEntity()))
            account.db.runDao().upsertAggregate(currentRun.toAggregate())
            account.db.stageDao().upsertReservations(
                listOf(historical.toEntity(), currentReservation.toEntity()),
            )
            account.db.stageDao().upsertStage(sample.stageState!!.copy(assessmentId = current.id).toEntity())
            changeToDistance(sample)
            val snapshot = prepared()
            assertEquals(currentRun.tracking.distanceMeters, snapshot.preparedGoalSnapshot!!.goal!!.distanceMeters)
            assertEquals(
                current.id,
                account.db
                    .stageDao()
                    .getStage(owner)!!
                    .toDomain()
                    .assessmentId,
            )
            assertEquals(
                current.id,
                account.db
                    .stageLadderDao()
                    .get(snapshot.ladderId.toString())!!
                    .toDomain()
                    .basisMeasurementId,
            )
            assertEquals(
                currentRun.id,
                account.db
                    .stageDao()
                    .observeHistory(owner)
                    .first()
                    .single()
                    .toDomain()
                    .referenceRunId,
            )
        }

    @Test
    fun `근거 run이 없으면 미선택 측정을 대신 쓰지 않고 명시적으로 실패한다`() =
        runTest {
            val sample = seed(SampleScenario.STAGE_WEEK_3X_FRESH)
            sample.runs.forEach { account.db.runDao().deleteRun(it.id.toString()) }
            val reassessed = SampleRunGenerator.generate(SampleScenario.STAGE_LATE_OLD_LADDER_PASS, 176, clock, account.userId)
            val unselected = reassessed.measurements.single { it.type == MeasurementType.REASSESSMENT }
            account.db.stageDao().upsertMeasurements(listOf(unselected.toEntity()))
            account.db.runDao().upsertAggregate(reassessed.runs.single { it.id == unselected.runId }.toAggregate())
            changeToDistance(sample)
            val before = account.db.stageDao().getStage(owner)
            val result = repository().prepareStart(request())
            assertEquals(DomainResult.Failure(DomainError.Validation("STAGE_PREPARATION_MISSING_BASIS_RUN")), result)
            assertEquals(before, account.db.stageDao().getStage(owner))
            assertTrue(account.outbox().isEmpty())
        }

    @Test
    fun `만기 빈도 예약은 프로필 메타데이터를 보존하고 foundation에만 올린다`() =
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
            prepared()
            assertEquals(
                4,
                account.db
                    .userProfileDao()
                    .get(owner)!!
                    .weeklyFrequency,
            )
            assertEquals(
                7L,
                account.db
                    .userProfileDao()
                    .get(owner)!!
                    .revision,
            )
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
            val before = account.outbox()
            prepared()
            assertEquals(before, account.outbox())
        }

    @Test
    fun `RECORD의 raw null 목표는 거리만 있는 예약 목표와 같아서 교체하지 않는다`() =
        runTest {
            val sample = seed(SampleScenario.STAGE_REDUCE_PENDING)
            val profile = sample.profile.copy(goal = null)
            account.db.userProfileDao().upsert(profile.toEntity(7, clock.now()))
            val reservation =
                sample.ladderReservations.single().copy(
                    goal = Goal(Axis.RECORD, distanceMeters = profile.targetDistanceMeters),
                )
            assertEquals(LadderReservationStatus.APPLIED, reservation.status)
            account.db.stageDao().upsertReservations(listOf(reservation.toEntity()))
            val snapshot = prepared()
            assertEquals(sample.stageState!!.ladderId, snapshot.ladderId)
            assertEquals(sample.stageState!!.currentStageNumber, snapshot.currentStageNumber)
            assertTrue(
                account.db
                    .stageDao()
                    .observeHistory(owner)
                    .first()
                    .isEmpty(),
            )
            assertTrue(account.outbox().isEmpty())
            val canonical = profile.copy(goal = reservation.goal)
            account.db.userProfileDao().upsert(canonical.toEntity(7, clock.now()))
            assertEquals(snapshot, prepared())
        }

    private suspend fun assertMissingBasisRollback(
        sample: SampleBundle,
        failure: String,
    ) {
        assertTrue(sample.ladderReservations.any { it.status == LadderReservationStatus.APPLIED })
        changeToDistance(sample)
        clock.advance(Duration.ofDays(7))
        val before = rows()
        assertEquals(
            DomainResult.Failure(DomainError.Validation("STAGE_PREPARATION_$failure")),
            repository().prepareStart(request()),
        )
        assertEquals(before, rows())
    }

    private fun rows(): Map<String, List<List<String?>>> =
        listOf(
            "user_profiles",
            "goal_change_reservations",
            "stage_states",
            "measurement_results",
            "ladder_reservations",
            "stage_ladders",
            "ladder_replacement_history",
            "weekly_run_guides",
            "weekly_run_guide_runs",
            "stage_rule_cursor",
            "runs",
            "outbox",
        ).associateWith { table ->
            account.db.openHelper.readableDatabase.query("SELECT * FROM $table ORDER BY rowid").use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        add((0 until cursor.columnCount).map { if (cursor.isNull(it)) null else cursor.getString(it) })
                    }
                }
            }
        }
}
