package com.learnrun.core.data.onboarding

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.records.WeightRecordRepositoryImpl
import com.learnrun.core.data.repository.ProfileRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.errorOrNull
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.GoalChangeField
import com.learnrun.core.domain.model.GoalChangeStatus
import com.learnrun.core.domain.model.GoalChangeValue
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.onboarding.GoalChangePlan
import com.learnrun.core.domain.onboarding.GoalChangePlanner
import com.learnrun.core.domain.onboarding.GoalEdit
import com.learnrun.core.domain.onboarding.GoalInput
import com.learnrun.core.domain.port.GoalChangeInput
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.records.WeightEntryPoint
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
import java.time.LocalDate
import java.util.UUID

// T070. 설정 목표 변경 계획을 001 ProfileRepository로 한 트랜잭션에 적용한다(research R5~R7).
// 체중 입력의 addManual(GOAL_CHANGE)은 US4 연결 뒤 T079에서 더한다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GoalSettingsRepositoryImplTest {
    // 2026-10-21(수) 10:00 KST
    private val clock = FixedClock(Instant.parse("2026-10-21T01:00:00Z"), RunFixtures.SEOUL)
    private val nextMonday = LocalDate.of(2026, 10, 26)
    private lateinit var account: TestAccount
    private lateinit var profiles: ProfileRepositoryImpl
    private lateinit var weights: WeightRecordRepositoryImpl
    private lateinit var repository: GoalSettingsRepositoryImpl

    private val thirtyMinutes = Duration.ofMinutes(30).toMillis()
    private val completed =
        UserProfile.initial(RunFixtures.USER_ID).copy(
            axis = Axis.DURATION,
            goal = Goal(Axis.DURATION, durationMs = thirtyMinutes),
            weeklyFrequency = 2,
        )

    private val stage =
        StageState(
            userId = RunFixtures.USER_ID,
            currentStageNumber = 3,
            reachedAt = clock.now().minus(Duration.ofDays(3)),
            axis = Axis.DURATION,
            maintenanceGoal = Goal(Axis.DURATION, durationMs = Duration.ofMinutes(20).toMillis()),
            challengeGoal = Goal(Axis.DURATION, durationMs = Duration.ofMinutes(25).toMillis()),
            targetPace = PaceRange(360.0, 480.0),
            ladderId = id(1),
            firstStageNumber = 1,
            firstStageGoal = Goal(Axis.DURATION, durationMs = Duration.ofMinutes(10).toMillis()),
            assessmentId = id(2),
            weeklyCompletedRuns = 1,
            belongingWeek = LocalDate.of(2026, 10, 19),
        )

    private fun id(n: Int) = Id(UUID.fromString("00000000-0000-4000-8000-%012d".format(n)))

    @Before
    fun setUp() {
        account = TestAccount.open()
        profiles = ProfileRepositoryImpl(account.databases, OutboxWriter(SeededIdGenerator(3)), clock, SeededIdGenerator(7))
        weights = WeightRecordRepositoryImpl(account.databases, OutboxWriter(SeededIdGenerator(5)), clock, SeededIdGenerator(9))
        repository = GoalSettingsRepositoryImpl(account.databases, profiles, weights, clock)
    }

    @After
    fun tearDown() = account.close()

    private suspend fun given(
        profile: UserProfile = completed,
        withStage: Boolean = true,
    ) {
        account.db.userProfileDao().upsert(profile.toEntity(null, null))
        if (withStage) account.db.stageDao().upsertStage(stage.toEntity())
    }

    private suspend fun plan(edit: GoalEdit): GoalChangePlan {
        val snapshot = repository.observe().first()
        return GoalChangePlanner.plan(snapshot.profile, snapshot.stage, snapshot.pending, edit, clock)
    }

    private suspend fun storedProfile() =
        account.db
            .userProfileDao()
            .get(account.userId.toString())!!
            .toDomain()

    private suspend fun storedStage() =
        account.db
            .stageDao()
            .observeStage(account.userId.toString())
            .first()

    private val distanceEdit = GoalEdit(Axis.DISTANCE, GoalInput(distanceMeters = 5_000.0), weeklyFrequency = 2)

    @Test
    fun `스테이지가 있어도 축과 목표는 즉시 바꾸고 사다리는 그대로 둔다`() =
        runTest {
            given()
            val before = storedStage()
            assertEquals(Unit, repository.apply(plan(distanceEdit)).getOrNull())
            assertEquals(Axis.DISTANCE, storedProfile().axis)
            assertEquals(Goal(Axis.DISTANCE, distanceMeters = 5_000.0), storedProfile().goal)
            assertTrue(
                repository
                    .observe()
                    .first()
                    .pending
                    .isEmpty(),
            )
            assertEquals(before, storedStage())
        }

    @Test
    fun `체중 줄이기로 바꾸며 받은 현재 체중은 GOAL_CHANGE 체중 기록과 함께 저장한다`() =
        runTest {
            given()
            val edit = GoalEdit(Axis.WEIGHT, GoalInput(targetWeightKg = 63.0), weeklyFrequency = 2)

            assertEquals(Unit, repository.apply(plan(edit), currentWeightKg = 70.0).getOrNull())

            assertEquals(Axis.WEIGHT, storedProfile().axis)
            assertEquals(Goal(Axis.WEIGHT, targetWeightKg = 63.0), storedProfile().goal)
            assertEquals(70.0, storedProfile().currentWeightKg)
            val record = weights.observeAll().first().single()
            assertEquals(70.0, record.weightKg, 0.0)
            assertEquals(WeightEntryPoint.GOAL_CHANGE, record.entryPoint)
        }

    @Test
    fun `체중 줄이기를 유지하고 현재 체중만 바꾸면 빈 patch와 함께 체중 기록 한 건만 저장한다`() =
        runTest {
            val weightGoal = Goal(Axis.WEIGHT, targetWeightKg = 63.0)
            given(completed.copy(axis = Axis.WEIGHT, goal = weightGoal, currentWeightKg = 70.0))
            val plan = plan(GoalEdit(Axis.WEIGHT, GoalInput(targetWeightKg = 63.0), weeklyFrequency = 2))
            // 스테이지가 있어 목표·빈도 변경이 없는 빈 예약 계획이 나온다. 체중이 있으면 ViewModel은 이 계획도 apply로 넘긴다.
            assertTrue((plan as GoalChangePlan.Reserve).isEmpty)

            assertEquals(Unit, repository.apply(plan, currentWeightKg = 71.0).getOrNull())

            assertEquals(Axis.WEIGHT, storedProfile().axis)
            assertEquals(weightGoal, storedProfile().goal)
            assertEquals(71.0, storedProfile().currentWeightKg)
            val record = weights.observeAll().first().single()
            assertEquals(71.0, record.weightKg, 0.0)
            assertEquals(WeightEntryPoint.GOAL_CHANGE, record.entryPoint)
        }

    @Test
    fun `체중 기록 저장이 실패하면 목표도 바꾸지 않는다`() =
        runTest {
            given()
            val edit = GoalEdit(Axis.WEIGHT, GoalInput(targetWeightKg = 63.0), weeklyFrequency = 2)

            assertTrue(repository.apply(plan(edit), currentWeightKg = 250.0).errorOrNull() is DomainError.Validation)

            assertEquals(Axis.DURATION, storedProfile().axis)
            assertTrue(weights.observeAll().first().isEmpty())
        }

    @Test
    fun `목표 patch와 주간 빈도 예약을 한 번에 적용한다`() =
        runTest {
            given()
            assertEquals(Unit, repository.apply(plan(distanceEdit.copy(weeklyFrequency = 4))).getOrNull())
            assertEquals(Axis.DISTANCE, storedProfile().axis)
            assertEquals(2, storedProfile().weeklyFrequency)
            val pending =
                repository
                    .observe()
                    .first()
                    .pending
                    .single()
            assertEquals(GoalChangeValue.WeeklyFrequency(4), pending.newValue)
            assertEquals(nextMonday, pending.effectiveOn)
        }

    @Test
    fun `기존 AXIS와 GOAL 예약은 취소하면서 새 목표를 바로 적용한다`() =
        runTest {
            given()
            profiles.reserveChange(GoalChangeInput(GoalChangeValue.AxisValue(Axis.DISTANCE)))
            profiles.reserveChange(GoalChangeInput(GoalChangeValue.GoalValue(Goal(Axis.DISTANCE, distanceMeters = 5_000.0))))
            val before = repository.observe().first().pending
            repository.apply(plan(distanceEdit.copy(goal = GoalInput(distanceMeters = 7_000.0), weeklyFrequency = 3)))
            assertEquals(7_000.0, storedProfile().goal!!.distanceMeters)
            assertEquals(
                listOf(GoalChangeField.WEEKLY_FREQUENCY),
                repository
                    .observe()
                    .first()
                    .pending
                    .map { it.field },
            )
            before.forEach {
                assertEquals(
                    GoalChangeStatus.CANCELLED,
                    account.db
                        .goalChangeReservationDao()
                        .get(it.id.toString())!!
                        .toDomain()
                        .getOrNull()!!
                        .status,
                )
            }
        }

    @Test
    fun `새 예약이 실패하면 앞서 한 patch와 예약 취소와 outbox를 모두 되돌린다`() =
        runTest {
            given()
            profiles.reserveChange(GoalChangeInput(GoalChangeValue.WeeklyFrequency(3)))
            val before = repository.observe().first().pending
            val outbox = account.outbox()
            val change = plan(distanceEdit) as GoalChangePlan.Reserve
            val failing =
                change.copy(
                    cancelIds = before.map { it.id },
                    changes = listOf(GoalChangeInput(GoalChangeValue.WeeklyFrequency(9))),
                )
            assertTrue(repository.apply(failing).errorOrNull() is DomainError.Validation)
            assertEquals(completed, storedProfile())
            assertEquals(before, repository.observe().first().pending)
            assertEquals(outbox, account.outbox())
        }

    @Test
    fun `DB 쓰기가 실패하면 patch와 예약 취소도 되돌린다`() =
        runTest {
            given()
            profiles.reserveChange(GoalChangeInput(GoalChangeValue.WeeklyFrequency(3)))
            val before = repository.observe().first().pending
            val outbox = account.outbox()
            // 취소와 patch의 outbox까지 성공한 뒤 새 예약의 outbox에서 실패한다.
            account.failOn("outbox", condition = "(SELECT count(*) FROM outbox) >= ${outbox.size + 2}")
            assertTrue(repository.apply(plan(distanceEdit.copy(weeklyFrequency = 4))).errorOrNull() is DomainError.Unavailable)
            account.clearFailures("outbox")
            assertEquals(completed, storedProfile())
            assertEquals(before, repository.observe().first().pending)
            assertEquals(outbox, account.outbox())
        }

    @Test
    fun `목표 값을 비워도 즉시 저장한다`() =
        runTest {
            given()
            assertEquals(Unit, repository.apply(plan(GoalEdit(Axis.DISTANCE, GoalInput(), 2))).getOrNull())
            assertEquals(Axis.DISTANCE, storedProfile().axis)
            assertNull(storedProfile().goal)
        }

    @Test
    fun `주간 빈도 예약을 취소하면 대기 목록에서 빠진다`() =
        runTest {
            given()
            repository.apply(plan(distanceEdit.copy(weeklyFrequency = 4)))
            val reservation =
                repository
                    .observe()
                    .first()
                    .pending
                    .single()
            assertEquals(Unit, repository.cancel(reservation.id).getOrNull())
            assertTrue(
                repository
                    .observe()
                    .first()
                    .pending
                    .isEmpty(),
            )
        }

    @Test
    fun `스테이지가 없으면 목표와 주간 빈도를 바로 바꾼다`() =
        runTest {
            given(withStage = false)
            assertEquals(Unit, repository.apply(plan(distanceEdit.copy(weeklyFrequency = 3))).getOrNull())
            assertEquals(Axis.DISTANCE, storedProfile().axis)
            assertEquals(3, storedProfile().weeklyFrequency)
            assertTrue(
                repository
                    .observe()
                    .first()
                    .pending
                    .isEmpty(),
            )
        }

    @Test
    fun `측정 기록이 없으면 마지막 유효 측정은 없다`() =
        runTest {
            given()
            assertNull(repository.observe().first().lastValidMeasurement)
        }
}
