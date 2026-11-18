package com.learnrun.core.data.repository

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.fixtures.fake.FakeStageRuleEngine
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.util.UUID

// T044
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StageRepositoryImplTest {
    private val clock = FixedClock(RunFixtures.START, RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(44)
    private lateinit var account: TestAccount

    private val measurementId = Id(UUID.fromString("cccccccc-cccc-4ccc-8ccc-000000000001"))
    private val reservationId = Id(UUID.fromString("dddddddd-dddd-4ddd-8ddd-000000000001"))
    private val firstGoal = Goal(Axis.DURATION, durationMs = 600_000)

    @Before
    fun setUp() {
        account = TestAccount.open()
        runBlocking {
            account.db.userProfileDao().upsert(UserProfile.initial(account.userId).copy(weeklyFrequency = 2).toEntity(null, null))
        }
    }

    @After
    fun tearDown() = account.close()

    private fun repository(topStage: Boolean = false) =
        StageRepositoryImpl(account.databases, OutboxWriter(ids), clock, FakeStageRuleEngine(SeededIdGenerator(7), topStage))

    private suspend fun seedReservation(boundary: ReservationBoundary) {
        val measurement =
            MeasurementResult(
                id = measurementId,
                userId = account.userId,
                runId = RunFixtures.runId(9),
                type = if (boundary == ReservationBoundary.INITIAL_SELECTION) MeasurementType.FIRST else MeasurementType.REASSESSMENT,
                configuration = AssessmentConfiguration.COMFORTABLE,
                sustainedMs = 900_000,
                distanceMeters = 2200.0,
                comfortablePaceSecPerKm = 410.0,
                endReason = MeasurementEndReason.USER,
                perceivedExertion = 3,
                valid = true,
                invalidReason = null,
                measuredAt = RunFixtures.START.minusSeconds(3600),
                axis = Axis.DURATION,
                goal = Goal(Axis.DURATION, durationMs = 1_800_000),
                estimatedTargetTimeMs = null,
            )
        val reservation =
            LadderReservation(
                id = reservationId,
                userId = account.userId,
                measurementId = measurementId,
                axis = Axis.DURATION,
                goal = Goal(Axis.DURATION, durationMs = 1_800_000),
                recommendedFirstGoal = firstGoal,
                reason = "MEASURED",
                recommendedPace = PaceRange(390.0, 430.0),
                choice = null,
                selectedFirstGoal = null,
                selectedAt = null,
                boundary = boundary,
                status = LadderReservationStatus.AWAITING_SELECTION,
                appliedLadderId = null,
                startStageNumber = null,
                appliedAt = null,
                appliedWeek = null,
            )
        val dao = account.db.stageDao()
        dao.upsertMeasurements(listOf(measurement.toEntity()))
        dao.upsertReservations(listOf(reservation.toEntity()))
    }

    private suspend fun seedStage(): StageState {
        val state =
            StageState(
                userId = account.userId,
                currentStageNumber = 4,
                reachedAt = RunFixtures.START.minusSeconds(86_400 * 10L),
                axis = Axis.DURATION,
                maintenanceGoal = Goal(Axis.DURATION, durationMs = 900_000),
                challengeGoal = Goal(Axis.DURATION, durationMs = 1_200_000),
                targetPace = PaceRange(390.0, 430.0),
                ladderId = RunFixtures.LADDER_ID,
                firstStageNumber = 1,
                firstStageGoal = Goal(Axis.DURATION, durationMs = 300_000),
                assessmentId = Id(UUID.fromString("cccccccc-cccc-4ccc-8ccc-000000000000")),
                weeklyCompletedRuns = 1,
                belongingWeek = LocalDate.of(2026, 10, 19),
            )
        account.db.stageDao().upsertStage(state.toEntity())
        return state
    }

    private suspend fun reservation() = repository().observeReservations().first().single { it.id == reservationId }

    @Test
    fun `첫 측정 선택은 예약 APPLIED·첫 StageState·outbox를 함께 저장한다`() =
        runTest {
            seedReservation(ReservationBoundary.INITIAL_SELECTION)
            val repository = repository()

            val state = repository.selectLadder(reservationId, LadderChoice.DEFAULT).getOrNull()!!

            assertEquals(state, repository.observe().first())
            assertEquals(1, state.currentStageNumber)
            assertEquals(firstGoal, state.maintenanceGoal)
            assertEquals(measurementId, state.assessmentId)
            assertNotNull(state.challengeGoal)
            assertNotNull(state.journeyId)
            assertNotNull(state.journeyKind)
            val journey =
                account.db
                    .journeyDao()
                    .getJourney(state.journeyId.toString())!!
                    .toDomain()
            assertEquals(state.ladderId, journey.ladderId)
            assertEquals(state.journeyKind, journey.kind)
            val applied = reservation()
            assertEquals(LadderReservationStatus.APPLIED, applied.status)
            assertEquals(state.ladderId, applied.appliedLadderId)
            assertEquals(state.journeyId, applied.appliedJourneyId)
            assertEquals(LocalDate.of(2026, 10, 19), applied.appliedWeek)
            val row = account.outbox().single()
            assertEquals(OutboxKind.FOUNDATION, row.kind)
            assertTrue(row.payload.contains(state.ladderId.toString()))
            assertTrue(row.payload.contains("\"journeys\""))
            assertTrue(row.payload.contains(state.journeyId.toString()))
        }

    @Test
    fun `첫 측정 선택 저장이 실패하면 예약·StageState·outbox가 모두 없다`() =
        runTest {
            seedReservation(ReservationBoundary.INITIAL_SELECTION)
            account.failOn("stage_states")
            val repository = repository()

            val result = repository.selectLadder(reservationId, LadderChoice.DEFAULT)

            assertTrue(result is DomainResult.Failure)
            assertNull(repository.observe().first())
            assertEquals(LadderReservationStatus.AWAITING_SELECTION, reservation().status)
            assertTrue(account.outbox().isEmpty())
            assertTrue(
                account.db
                    .journeyDao()
                    .listJourneys(account.userId.toString())
                    .isEmpty(),
            )
        }

    @Test
    fun `최고 단계면 challengeGoal을 null로 저장한다`() =
        runTest {
            seedReservation(ReservationBoundary.INITIAL_SELECTION)
            val repository = repository(topStage = true)

            repository.selectLadder(reservationId, LadderChoice.DEFAULT)

            val stored = repository.observe().first()!!
            assertNull(stored.challengeGoal)
        }

    @Test
    fun `이전 재측정 예약은 새 RESERVED 상태로 바꾸지 않는다`() =
        runTest {
            val before = seedStage()
            seedReservation(ReservationBoundary.NEXT_STAGE_RUN)
            val repository = repository()

            val result = repository.selectLadder(reservationId, LadderChoice.EASIER)

            assertTrue(result is DomainResult.Failure)
            assertEquals(before, repository.observe().first())
            val selected = reservation()
            assertEquals(LadderReservationStatus.AWAITING_SELECTION, selected.status)
            assertNull(selected.choice)
            assertNull(selected.selectedAt)
            assertNull(selected.appliedLadderId)
            assertTrue(account.outbox().isEmpty())
        }

    @Test
    fun `이전 KEEP 선택을 새로 저장하지 않는다`() =
        runTest {
            val before = seedStage()
            seedReservation(ReservationBoundary.NEXT_STAGE_RUN)

            assertTrue(repository().selectLadder(reservationId, LadderChoice.KEEP) is DomainResult.Failure)

            val kept = reservation()
            assertEquals(LadderReservationStatus.AWAITING_SELECTION, kept.status)
            assertNull(kept.selectedFirstGoal)
            assertEquals(before, repository().observe().first())
        }

    @Test
    fun `첫 측정도 기본 선택만 받고 사용자가 고른 여정 목표를 저장한다`() =
        runTest {
            seedReservation(ReservationBoundary.INITIAL_SELECTION)
            for (choice in listOf(LadderChoice.EASIER, LadderChoice.KEEP)) {
                assertTrue(repository().selectLadder(reservationId, choice) is DomainResult.Failure)
                assertTrue(account.outbox().isEmpty())
            }
            val goal = Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 3500.0)
            val state = repository().selectLadder(reservationId, LadderChoice.DEFAULT, journeyGoal = goal).getOrNull()!!
            assertEquals(
                goal,
                account.db
                    .journeyDao()
                    .getJourney(state.journeyId.toString())!!
                    .toDomain()
                    .finalGoal,
            )
        }

    @Test
    fun `같은 예약을 다시 선택하면 거절한다`() =
        runTest {
            seedReservation(ReservationBoundary.INITIAL_SELECTION)
            val repository = repository()
            val first = repository.selectLadder(reservationId, LadderChoice.DEFAULT).getOrNull()!!

            val again = repository.selectLadder(reservationId, LadderChoice.EASIER)

            assertEquals(DomainResult.Failure(DomainError.Validation(ValidationCodes.INVALID_TRANSITION, "status")), again)
            assertEquals(first, repository.observe().first())
            assertEquals(1, account.outbox().size)
        }
}
