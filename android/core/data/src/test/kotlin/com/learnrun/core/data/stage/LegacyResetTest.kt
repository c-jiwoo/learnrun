package com.learnrun.core.data.stage

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.RepositoryFixtures
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.stage.usecase.ObserveTodayRunPlan
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.stage.JourneyStartBasis
import com.learnrun.core.domain.stage.DefaultJourneyRules
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.LadderIds
import com.learnrun.core.domain.stage.ProfileStageTarget
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageLadder
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.fixtures.SampleBundle
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.awaitCancellation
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
 * T128: `stage-1.x` 사다리만 있는 계정(FR-043, research §15). 다음 조회·출발 준비에서 마지막 적용 측정으로
 * `source = LEGACY_RESET`·`journeyIndex = 1` 여정을 "시작" 확인 없이 만들고 StageState를 새 여정 1단계로 바꾼다.
 * 교체 이력은 남기지 않고 이전 사다리·판정·XP 근거(run)는 그대로 둔다. 적용 측정이 없으면 `NEEDS_FIRST_ASSESSMENT`다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LegacyResetTest {
    private lateinit var account: TestAccount
    private val clock = FixedClock(Instant.parse("2026-10-19T00:00:00Z"), RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(128)
    private val outbox = OutboxWriter(ids)
    private val engine = StageRuleEngineImpl()
    private val owner get() = account.userId.toString()

    @Before
    fun setUp() {
        account = TestAccount.open()
    }

    @After
    fun tearDown() = account.close()

    private fun reader() =
        ObserveTodayRunPlan(
            account.databases,
            clock,
            engine,
            outbox,
            ClockTicker(ApplicationProvider.getApplicationContext<Context>(), clock) { awaitCancellation() },
        )

    private fun repository() = StageRepositoryImpl(account.databases, outbox, clock, engine, ids)

    private fun request() =
        RepositoryFixtures
            .maintenanceStart(RunFixtures.runId(128), clock.now())
            .copy(selection = RunSelection(RunSlotKind.MAINTENANCE))

    /**
     * 주 3회·현재 5단계의 stage-1.0.0 사다리 계정. 새 주 샘플은 stage-2.0.0 여정이라(T136) 같은 측정·예약으로
     * 1.6.0 전 고정 폭 사다리(1단계 12분)를 다시 만들고 여정 필드를 뗀다.
     */
    private suspend fun seedLegacy(): SampleBundle {
        val sample = legacySample(SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 128, clock, account.userId))
        assertFalse(sample.stageLadders.single().isJourney)
        assertNull(sample.stageState!!.journeyId)
        assertTrue(sample.journeys.isEmpty())
        account.seedJourneySample(sample)
        return sample
    }

    private fun legacySample(journey: SampleBundle): SampleBundle {
        val state = requireNotNull(journey.stageState)
        val firstGoal = Goal(Axis.DURATION, durationMs = 12L * 60_000)
        val reservation =
            journey.ladderReservations
                .single { it.appliedLadderId == state.ladderId }
                .copy(recommendedFirstGoal = firstGoal, selectedFirstGoal = firstGoal, appliedJourneyId = null, journeyKind = null)
        val calculator = LadderCalculator()
        val ladder =
            calculator.create(
                source = LadderSource.FIRST_ASSESSMENT,
                axis = Axis.DURATION,
                targetDistanceMeters = null,
                firstGoal = firstGoal,
                firstPace = reservation.recommendedPace,
                firstStageNumber = 1,
                basis =
                    LadderBasis(
                        userId = account.userId,
                        ladderReservationId = reservation.id,
                        basisMeasurementId = reservation.measurementId,
                    ),
                clock = FixedClock(requireNotNull(reservation.appliedAt), clock.zoneId()),
            )
        val step = requireNotNull(calculator.stepAt(ladder, state.currentStageNumber))
        return journey.copy(
            journeys = emptyList(),
            stageLadders = listOf(ladder),
            ladderReservations =
                journey.ladderReservations.map {
                    if (it.id == reservation.id) reservation.copy(appliedLadderId = ladder.id) else it
                },
            measurements = journey.measurements.map { it.copy(stageRuleVersion = null) },
            runs = journey.runs.map { it.copy(start = it.start.copy(journeyId = null, journeyKind = null, stageRuleVersion = null)) },
            stageState =
                state.copy(
                    ladderId = ladder.id,
                    axis = ladder.axis,
                    firstStageGoal = ladder.firstStageGoal,
                    maintenanceGoal = step.maintenanceGoal,
                    challengeGoal = step.challengeGoal,
                    targetPace = step.paceRange,
                    journeyId = null,
                    journeyKind = null,
                ),
        )
    }

    /** 첫 측정과 같은 규칙(× 0.9·버티기 조건)으로 마지막 적용 측정에서 계산한 여정이어야 한다. */
    private suspend fun assertLegacyJourney(
        sample: SampleBundle,
        profile: UserProfile = sample.profile,
    ): StageLadder {
        val old = sample.stageState!!
        val measurement = sample.measurements.single { it.id == old.assessmentId }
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
        val target = ProfileStageTarget.of(profile)!!
        val journeyTarget = AppliedProfileGoal.forJourney(target).let { ProfileStageTarget(it.axis, it.goal, null) }
        val preview = DefaultJourneyRules().firstJourney(measurement, journeyTarget)
        assertEquals(LadderSource.LEGACY_RESET, ladder.source)
        assertEquals(LadderIds.legacyResetId(account.userId, measurement.id), ladder.id)
        assertEquals(1, ladder.journeyIndex)
        assertNull(ladder.previousLadderId)
        assertEquals(measurement.id, ladder.basisMeasurementId)
        assertEquals(preview.kind, ladder.kind)
        assertEquals(preview.firstStageGoal, ladder.firstStageGoal)
        assertEquals(preview.maxStageNumber, ladder.maxStageNumber)
        assertEquals(1, ladder.firstStageNumber)

        val journey =
            account.db
                .journeyDao()
                .listJourneys(owner)
                .single()
                .toDomain()
        assertEquals(ladder.journeyId, journey.id)
        assertEquals(ladder.id, journey.ladderId)
        assertEquals(JourneyStartBasis.MEASUREMENT, journey.startBasis)
        assertEquals(measurement.id, journey.startBasisId)
        assertNull(journey.endedAt)

        val step = requireNotNull(LadderCalculator().stepAt(ladder, 1))
        assertEquals(
            old.copy(
                currentStageNumber = 1,
                reachedAt = clock.now(),
                axis = ladder.axis,
                maintenanceGoal = step.maintenanceGoal,
                challengeGoal = step.challengeGoal,
                targetPace = step.paceRange,
                ladderId = ladder.id,
                firstStageNumber = 1,
                firstStageGoal = ladder.firstStageGoal,
                journeyId = journey.id,
                journeyKind = journey.kind,
                belongingWeek = state.belongingWeek,
                weeklyCompletedRuns = state.weeklyCompletedRuns,
            ),
            state,
        )
        // 첫 여정을 만드는 것은 여정 전환이 아니라서 교체 이력이 없다(001 data-model §4-1·§11).
        assertTrue(
            account.db
                .stageDao()
                .observeHistory(owner)
                .first()
                .isEmpty(),
        )
        // 이전 사다리와 기록·판정은 그대로다.
        assertEquals(
            sample.stageLadders.single(),
            account.db
                .stageLadderDao()
                .get(old.ladderId.toString())!!
                .toDomain(),
        )
        sample.runs.forEach { run ->
            val saved =
                account.db
                    .runDao()
                    .getAggregate(run.id.toString())!!
                    .toDomain()
            assertEquals(run.judgement, saved.judgement)
            assertEquals(run.start, saved.start)
        }
        val foundation = account.outbox().single { it.kind == OutboxKind.FOUNDATION }
        assertTrue(foundation.payload.contains(journey.id.toString()))
        return ladder
    }

    @Test
    fun `조회는 stage-1 사다리 계정을 시작 확인 없이 LEGACY_RESET 첫 여정 1단계로 바꾸고 다시 조회해도 한 번만 만든다`() =
        runTest {
            val sample = seedLegacy()
            val plan = reader()().first()
            assertEquals(StageReadiness.READY, plan.readiness)
            assertEquals(1, plan.currentStageNumber)
            val ladder = assertLegacyJourney(sample)
            assertEquals(ladder.id, plan.ladderId)

            val after = account.journeyRows()
            clock.advance(Duration.ofMinutes(1))
            assertEquals(plan.copy(version = 0), reader()().first().copy(version = 0))
            assertEquals(after, account.journeyRows())
        }

    @Test
    fun `출발 준비도 같은 첫 여정을 만들고 새 여정 1단계 snapshot을 돌려준다`() =
        runTest {
            val sample = seedLegacy()
            val snapshot = repository().prepareStart(request()).getOrNull()!!
            val ladder = assertLegacyJourney(sample)
            assertEquals(ladder.id, snapshot.ladderId)
            assertEquals(1, snapshot.currentStageNumber)
            assertEquals(ladder.journeyId, snapshot.journeyId)
            assertEquals(ladder.kind, snapshot.journeyKind)
        }

    @Test
    fun `지금 프로필의 축과 목표로 첫 여정을 만들고 목표 변경 이력은 남기지 않는다`() =
        runTest {
            val sample = seedLegacy()
            val profile = sample.profile.copy(axis = Axis.DISTANCE, goal = Goal(Axis.DISTANCE, distanceMeters = 10_000.0))
            account.db.userProfileDao().upsert(profile.toEntity(null, null))
            reader()().first()
            val ladder = assertLegacyJourney(sample, profile)
            assertEquals(Axis.DISTANCE, ladder.axis)
            assertEquals(10_000.0, ladder.targetDistanceMeters)
        }

    @Test
    fun `적용 측정이 없으면 여정을 만들지 않고 NEEDS_FIRST_ASSESSMENT와 STAGE_NOT_READY다`() =
        runTest {
            val sample = seedLegacy()
            account.db.stageDao().upsertStage(sample.stageState!!.copy(assessmentId = ids.newId()).toEntity())
            val before = account.journeyRows()
            assertEquals(StageReadiness.NEEDS_FIRST_ASSESSMENT, reader()().first().readiness)
            assertEquals(before, account.journeyRows())
            assertEquals(
                DomainResult.Failure(DomainError.Validation("STAGE_NOT_READY", "assessmentId")),
                repository().prepareStart(request()),
            )
            assertEquals(before, account.journeyRows())
        }
}
