package com.learnrun.core.data.stage

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.ContinuousSegment
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.port.InitialLadder
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.StageRuleEngine
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.WeeklyPlanner
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryRepositories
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
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CreateInitialLadderStorageTest {
    private lateinit var account: TestAccount
    private val engine = StageRuleEngineImpl()
    private val now = Instant.parse("2026-10-18T14:59:59Z")
    private val clock = FixedClock(now, RunFixtures.SEOUL)
    private val week = LocalDate.of(2026, 10, 12)
    private val reservationId = Id(UUID(0, 1))
    private val measurementId = Id(UUID(0, 2))

    @Before
    fun setUp() {
        account = TestAccount.open()
    }

    @After
    fun tearDown() = account.close()

    private fun repository(applicationClock: Clock = clock) =
        StageRepositoryImpl(account.databases, OutboxWriter(SeededIdGenerator(20)), applicationClock, engine)

    private suspend fun profile(frequency: Int?) {
        account.db.userProfileDao().upsert(
            UserProfile.initial(account.userId).copy(weeklyFrequency = frequency).toEntity(null, null),
        )
    }

    private suspend fun seed(): LadderReservation {
        val goal = Goal(Axis.DURATION, durationMs = 1_200_000)
        val measurement =
            MeasurementResult(
                id = measurementId,
                userId = account.userId,
                runId = RunFixtures.runId(99),
                type = MeasurementType.FIRST,
                configuration = AssessmentConfiguration.COMFORTABLE,
                sustainedMs = 1_500_000,
                distanceMeters = 3000.0,
                comfortablePaceSecPerKm = 400.0,
                endReason = MeasurementEndReason.USER,
                perceivedExertion = 3,
                valid = true,
                invalidReason = null,
                measuredAt = now.minusSeconds(3600),
                axis = Axis.DURATION,
                goal = goal,
                estimatedTargetTimeMs = null,
            )
        val reservation =
            LadderReservation(
                id = reservationId,
                userId = account.userId,
                measurementId = measurementId,
                axis = goal.axis,
                goal = goal,
                recommendedFirstGoal = goal,
                reason = "MEASURED",
                recommendedPace = PaceRange(385.0, 415.0),
                choice = null,
                selectedFirstGoal = null,
                selectedAt = null,
                boundary = ReservationBoundary.INITIAL_SELECTION,
                status = LadderReservationStatus.AWAITING_SELECTION,
                appliedLadderId = null,
                startStageNumber = null,
                appliedAt = null,
                appliedWeek = null,
            )
        account.db.stageDao().upsertMeasurements(listOf(measurement.toEntity()))
        account.db.stageDao().upsertReservations(listOf(reservation.toEntity()))
        return reservation
    }

    @Test
    fun `N2 N5는 저장한 프로필에서 읽고 첫 사다리 guide와 함께 저장한다`() =
        runTest {
            val reservation = seed()
            for (frequency in listOf(2, 5)) {
                profile(frequency)
                if (frequency == 5) {
                    // 첫 시도 실패 뒤 같은 예약을 재선택해도 실제 저장된 N을 다시 읽는다.
                    account.clearFailures("outbox")
                } else {
                    account.failOn("outbox")
                }
                val result = repository().selectLadder(reservationId, LadderChoice.DEFAULT)
                if (frequency == 2) {
                    assertTrue(result is DomainResult.Failure)
                    assertEmptySelection()
                } else {
                    val state = result.getOrNull()!!
                    val ladder =
                        account.db
                            .stageLadderDao()
                            .get(state.ladderId.toString())!!
                            .toDomain()
                    val guide =
                        account.db
                            .weeklyRunGuideDao()
                            .get(account.userId.toString(), week)!!
                            .toDomain()
                    assertEquals(engine.createInitialLadder(reservation, LadderChoice.DEFAULT, frequency, clock).ladder, ladder)
                    assertEquals(frequency, guide.weeklyFrequency)
                    assertEquals(WeeklyPlanner().slotKinds(frequency), guide.slotKinds)
                    assertEquals(0, guide.completedRuns)
                    assertEquals(state.maintenanceGoal, ladder.firstStageGoal)
                    assertEquals(1, account.outbox().size)
                }
            }
        }

    @Test
    fun `N2도 실제 첫 guide로 저장한다`() =
        runTest {
            seed()
            profile(2)
            assertTrue(repository().selectLadder(reservationId, LadderChoice.DEFAULT) is DomainResult.Success)
            val guide =
                account.db
                    .weeklyRunGuideDao()
                    .get(account.userId.toString(), week)!!
                    .toDomain()
            assertEquals(2, guide.weeklyFrequency)
            assertEquals(WeeklyPlanner().slotKinds(2), guide.slotKinds)
        }

    @Test
    fun `guide 저장 실패는 예약 상태 사다리 outbox를 모두 롤백한다`() =
        runTest {
            seed()
            profile(5)
            account.failOn("weekly_run_guides")
            assertTrue(repository().selectLadder(reservationId, LadderChoice.DEFAULT) is DomainResult.Failure)
            assertEmptySelection()
        }

    @Test
    fun `프로필이나 N이 없으면 도메인 검증 실패이며 KEEP도 저장하지 않는다`() =
        runTest {
            seed()
            val missing = DomainResult.Failure(DomainError.Validation(ValidationCodes.REQUIRED, "weeklyFrequency"))
            assertEquals(missing, repository().selectLadder(reservationId, LadderChoice.DEFAULT))
            profile(null)
            assertEquals(missing, repository().selectLadder(reservationId, LadderChoice.DEFAULT))
            assertEquals(
                DomainResult.Failure(DomainError.Validation(ValidationCodes.NOT_ALLOWED, "choice")),
                repository().selectLadder(reservationId, LadderChoice.KEEP),
            )
            assertEmptySelection()
        }

    @Test
    fun `월요일을 넘기는 clock도 적용 시각과 주는 한 번만 결정한다`() =
        runTest {
            seed()
            profile(2)
            var reads = 0
            val advancingClock =
                object : Clock {
                    override fun now(): Instant = now.plusSeconds((reads++ * 2).toLong())

                    override fun zoneId(): ZoneId = RunFixtures.SEOUL
                }
            val state = repository(advancingClock).selectLadder(reservationId, LadderChoice.DEFAULT).getOrNull()!!
            val applied =
                account.db
                    .stageDao()
                    .getReservation(reservationId.toString())!!
                    .toDomain()
            val ladder =
                account.db
                    .stageLadderDao()
                    .get(state.ladderId.toString())!!
                    .toDomain()
            val guide =
                account.db
                    .weeklyRunGuideDao()
                    .get(account.userId.toString(), week)!!
                    .toDomain()
            assertEquals(1, reads)
            assertEquals(now, state.reachedAt)
            assertEquals(now, applied.appliedAt)
            assertEquals(now, applied.selectedAt)
            assertEquals(now, ladder.appliedAt)
            assertEquals(now, ladder.createdAt)
            assertEquals(now, guide.createdAt)
            assertEquals(week, state.belongingWeek)
            assertEquals(week, applied.appliedWeek)
            assertEquals(week, guide.weekStart)
        }

    @Test
    fun `미구현 prepare와 판정은 예약과 PENDING을 보존한다`() =
        runTest {
            val reservation = seed()
            profile(2)
            val state = repository().selectLadder(reservationId, LadderChoice.DEFAULT).getOrNull()!!
            val decision = engine.prepare(state, listOf(reservation), clock)
            assertEquals(state, decision.stageState)
            assertEquals(listOf(reservation), decision.reservations)
            assertNull(decision.replacement)
            val run = RunFixtures.fullRun().copy(judgement = Judgement.initial())
            val judgement = engine.applyJudgement(state, run)
            assertEquals(run.judgement, judgement.judgement)
            assertNull(judgement.stageState)
        }

    @Test
    fun `in memory 저장소도 연결된 프로필의 N2 N5를 규칙 엔진에 전달한다`() =
        runTest {
            val reservation = seed()
            for (frequency in listOf(2, 5)) {
                var suppliedFrequency: Int? = null
                val recordingEngine =
                    object : StageRuleEngine by engine {
                        override fun createInitialLadder(
                            reservation: LadderReservation,
                            choice: LadderChoice,
                            weeklyFrequency: Int,
                            clock: Clock,
                            journeyGoal: Goal?,
                            longestContinuous: ContinuousSegment?,
                        ): InitialLadder {
                            suppliedFrequency = weeklyFrequency
                            return engine.createInitialLadder(reservation, choice, weeklyFrequency, clock)
                        }
                    }
                val repositories = InMemoryRepositories(account.userId, clock, SeededIdGenerator(91), emptyMap(), recordingEngine)
                assertTrue(repositories.profile.patch(ProfilePatch(weeklyFrequency = Patch.Set(frequency))) is DomainResult.Success)
                repositories.stage.put(null, listOf(reservation), emptyList())
                assertTrue(repositories.stage.selectLadder(reservation.id, LadderChoice.DEFAULT) is DomainResult.Success)
                assertEquals(frequency, suppliedFrequency)
            }
        }

    private suspend fun assertEmptySelection() {
        assertNull(repository().observe().first())
        assertEquals(
            LadderReservationStatus.AWAITING_SELECTION,
            repository()
                .observeReservations()
                .first()
                .single()
                .status,
        )
        assertTrue(
            account.db
                .stageLadderDao()
                .list(account.userId.toString())
                .isEmpty(),
        )
        assertNull(account.db.weeklyRunGuideDao().get(account.userId.toString(), week))
        assertTrue(account.outbox().isEmpty())
    }
}
