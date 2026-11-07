package com.learnrun.core.data.stage

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.RepositoryFixtures
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.stage.JourneyEndReason
import com.learnrun.core.domain.model.stage.JourneyStartBasis
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReplacementReason
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.stage.DefaultReassessmentLevelRule
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.ReassessmentJourneyRepository
import com.learnrun.core.domain.stage.ReassessmentLevel
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.WeekCalendar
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/**
 * T159: 여정 중간 재측정의 새 여정 수락(FR-035·041). 측정이 지금 여정 1단계보다 낮아 003이 새 여정 제안(AWAITING_SELECTION)을
 * 보여 준 뒤 사용자가 받아들이면, 예약 APPLIED와 `source = REASSESSMENT` 여정·001 Journey 종료·생성·StageState·이력을
 * 한 트랜잭션에 저장한다. 받아들이지 않으면 004는 아무것도 저장하지 않는다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReassessmentJourneyTest {
    private lateinit var account: TestAccount
    private lateinit var sample: SampleBundle
    private val clock = FixedClock(Instant.parse("2026-10-19T00:00:00Z"), RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(159)
    private val outbox = OutboxWriter(ids)
    private val owner get() = account.userId.toString()

    @Before
    fun setUp() {
        account = TestAccount.open()
    }

    @After
    fun tearDown() = account.close()

    private fun repository() = StageRepositoryImpl(account.databases, outbox, clock, StageRuleEngineImpl(), ids)

    private val reassessment: ReassessmentJourneyRepository get() = repository()

    /** 시간 고정 30분 늘리기 여정 6단계 계정에 [distanceMeters]·[sustainedMs] 재측정과 그 제안 예약을 넣는다. */
    private suspend fun seed(
        distanceMeters: Double = 1_800.0,
        sustainedMs: Long = 1_200_000,
    ): Pair<MeasurementResult, LadderReservation> {
        sample = SampleRunGenerator.generate(SampleScenario.STAGE_SECOND_RUN_CHALLENGE_PASS, 159, clock, account.userId)
        account.seedJourneySample(sample)
        val first = sample.measurements.single { it.id == sample.stageState!!.assessmentId }
        val measurement =
            first.copy(
                id = ids.newId(),
                runId = ids.newId(),
                type = MeasurementType.REASSESSMENT,
                distanceMeters = distanceMeters,
                sustainedMs = sustainedMs,
                comfortablePaceSecPerKm = sustainedMs / distanceMeters,
                measuredAt = clock.now().minusSeconds(3_600),
            )
        val level = DefaultReassessmentLevelRule().evaluate(sample.stageLadders.single(), sample.stageState!!, measurement, null)
        val proposal = (level as? ReassessmentLevel.BelowFirstStage)?.proposal
        val reservation =
            sample.ladderReservations.single().copy(
                id = ids.newId(),
                measurementId = measurement.id,
                recommendedFirstGoal = proposal?.firstStageGoal ?: sample.stageState!!.firstStageGoal,
                recommendedPace = proposal?.firstPaceRange ?: sample.stageState!!.targetPace,
                reason = "REASSESSMENT",
                choice = null,
                selectedFirstGoal = null,
                selectedAt = null,
                boundary = ReservationBoundary.INITIAL_SELECTION,
                status = LadderReservationStatus.AWAITING_SELECTION,
                appliedLadderId = null,
                startStageNumber = null,
                appliedAt = null,
                appliedWeek = null,
                appliedJourneyId = null,
                journeyKind = proposal?.kind,
            )
        assertTrue("${reservation.validate()}", reservation.validate() is DomainResult.Success)
        account.db.stageDao().upsertMeasurements(listOf(measurement.toEntity()))
        account.db.stageDao().upsertReservations(listOf(reservation.toEntity()))
        return measurement to reservation
    }

    @Test
    fun `새 여정 제안을 받아들이면 예약 APPLIED와 REASSESSMENT 여정 Journey StageState 이력을 한 트랜잭션에 저장한다`() =
        runTest {
            val (measurement, reservation) = seed()
            val old = requireNotNull(sample.stageState)
            val oldLadder = sample.stageLadders.single()
            val oldJourney = sample.journeys.single()

            val before = account.journeyRows()
            account.failOn("outbox")
            assertEquals(DomainResult.Failure(DomainError.Unavailable()), reassessment.acceptReassessmentJourney(reservation.id))
            assertEquals(before, account.journeyRows())
            account.clearFailures("outbox")

            val saved = reassessment.acceptReassessmentJourney(reservation.id).getOrNull()!!
            val now = clock.now()
            val state =
                account.db
                    .stageDao()
                    .getStage(owner)!!
                    .toDomain()
            assertEquals(saved, state)
            val ladder =
                account.db
                    .stageLadderDao()
                    .get(state.ladderId.toString())!!
                    .toDomain()
            assertEquals(LadderSource.REASSESSMENT, ladder.source)
            assertEquals(2, ladder.journeyIndex)
            assertEquals(oldLadder.id, ladder.previousLadderId)
            assertEquals(reservation.id, ladder.ladderReservationId)
            assertEquals(measurement.id, ladder.basisMeasurementId)
            assertEquals(reservation.recommendedFirstGoal, ladder.firstStageGoal)
            val step = requireNotNull(LadderCalculator().stepAt(ladder, 1))
            assertEquals(
                old.copy(
                    currentStageNumber = 1,
                    reachedAt = now,
                    maintenanceGoal = step.maintenanceGoal,
                    challengeGoal = step.challengeGoal,
                    targetPace = step.paceRange,
                    ladderId = ladder.id,
                    firstStageGoal = ladder.firstStageGoal,
                    assessmentId = measurement.id,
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
                oldJourney.copy(endedAt = now, endReason = JourneyEndReason.REASSESSMENT),
                journeys.single { it.id == oldJourney.id },
            )
            val journey = journeys.single { it.id == ladder.journeyId }
            assertEquals(JourneyStartBasis.MEASUREMENT, journey.startBasis)
            assertEquals(measurement.id, journey.startBasisId)
            assertNull(journey.endedAt)

            val history =
                account.db
                    .stageDao()
                    .observeHistory(owner)
                    .first()
                    .single()
                    .toDomain()
            assertEquals(LadderReplacementReason.REASSESSMENT, history.reason)
            assertEquals(measurement.runId, history.referenceRunId)
            assertEquals(measurement.id, history.referenceMeasurementId)
            assertEquals(oldJourney.id, history.previousJourneyId)
            assertEquals(journey.id, history.newJourneyId)
            assertEquals(old.currentStageNumber, history.previousLastStageNumber)

            assertEquals(
                reservation.copy(
                    choice = LadderChoice.DEFAULT,
                    selectedFirstGoal = ladder.firstStageGoal,
                    selectedAt = now,
                    status = LadderReservationStatus.APPLIED,
                    appliedLadderId = ladder.id,
                    startStageNumber = 1,
                    appliedAt = now,
                    appliedWeek = WeekCalendar.weekOf(now, clock.zoneId()),
                    appliedJourneyId = journey.id,
                    journeyKind = journey.kind,
                ),
                account.db
                    .stageDao()
                    .getReservation(reservation.id.toString())!!
                    .toDomain(),
            )
            val mutation = account.outbox().single { it.kind == OutboxKind.FOUNDATION }
            assertTrue(mutation.payload.contains(journey.id.toString()) && mutation.payload.contains(reservation.id.toString()))
            assertEquals(
                oldLadder,
                account.db
                    .stageLadderDao()
                    .get(oldLadder.id.toString())!!
                    .toDomain(),
            )

            // 같은 제안을 다시 받아들일 수 없다.
            val after = account.journeyRows()
            assertEquals(
                DomainResult.Failure(DomainError.Validation("INVALID_TRANSITION", "status")),
                reassessment.acceptReassessmentJourney(reservation.id),
            )
            assertEquals(after, account.journeyRows())
        }

    @Test
    fun `받아들이기 전에는 조회와 출발 준비가 제안 예약으로 여정을 만들지 않는다`() =
        runTest {
            val (_, reservation) = seed()
            val snapshot =
                repository()
                    .prepareStart(
                        RepositoryFixtures
                            .maintenanceStart(RunFixtures.runId(159), clock.now())
                            .copy(selection = RunSelection(RunSlotKind.MAINTENANCE)),
                    ).getOrNull()!!
            assertEquals(sample.stageState!!.ladderId, snapshot.ladderId)
            assertEquals(
                LadderReservationStatus.AWAITING_SELECTION,
                account.db
                    .stageDao()
                    .getReservation(reservation.id.toString())!!
                    .toDomain()
                    .status,
            )
            assertEquals(
                1,
                account.db
                    .journeyDao()
                    .listJourneys(owner)
                    .size,
            )
            assertTrue(
                account.db
                    .stageDao()
                    .observeHistory(owner)
                    .first()
                    .isEmpty(),
            )
        }

    @Test
    fun `측정이 지금 여정 1단계 이상이면 새 여정을 만들지 않고 아무것도 저장하지 않는다`() =
        runTest {
            val (_, reservation) = seed(distanceMeters = 6_000.0, sustainedMs = 1_800_000)
            val before = account.journeyRows()
            assertEquals(
                DomainResult.Failure(DomainError.Validation("NOT_ALLOWED", "reservation")),
                reassessment.acceptReassessmentJourney(reservation.id),
            )
            assertEquals(before, account.journeyRows())
        }
}
