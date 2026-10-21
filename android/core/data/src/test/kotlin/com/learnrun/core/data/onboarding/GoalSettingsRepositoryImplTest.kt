package com.learnrun.core.data.onboarding

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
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
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Ignore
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
        repository = GoalSettingsRepositoryImpl(account.databases, profiles)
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
    fun `스테이지가 있으면 축과 목표를 다음 주 월요일 예약으로 저장하고 프로필과 스테이지는 그대로 둔다`() =
        runTest {
            given()
            val stageBefore = storedStage()

            assertEquals(Unit, repository.apply(plan(distanceEdit)).getOrNull())

            val pending = repository.observe().first().pending
            assertEquals(setOf(GoalChangeField.AXIS, GoalChangeField.GOAL), pending.map { it.field }.toSet())
            assertTrue(pending.all { it.effectiveOn == nextMonday })
            assertEquals(completed, storedProfile())
            assertEquals(stageBefore, storedStage())
        }

    @Test
    fun `대기 예약을 다시 바꾸면 이전 예약을 취소하고 새 예약만 남긴다`() =
        runTest {
            given()
            repository.apply(plan(distanceEdit))

            repository.apply(plan(distanceEdit.copy(goal = GoalInput(distanceMeters = 7_000.0))))

            val pending = repository.observe().first().pending
            assertEquals(setOf(GoalChangeField.AXIS, GoalChangeField.GOAL), pending.map { it.field }.toSet())
            val goal = pending.single { it.field == GoalChangeField.GOAL }.newValue as GoalChangeValue.GoalValue
            assertEquals(7_000.0, goal.goal.distanceMeters)
            assertEquals(
                2,
                account.db
                    .goalChangeReservationDao()
                    .listPending(account.userId.toString())
                    .size,
            )
        }

    @Test
    fun `예약 중 하나가 실패하면 앞서 한 취소도 되돌린다`() =
        runTest {
            given()
            repository.apply(plan(distanceEdit))
            val before = repository.observe().first().pending
            // 대기 예약을 취소하고 주간 빈도 3회를 예약한 뒤, 범위 밖 9회 예약에서 실패시킨다.
            val failing =
                GoalChangePlan.Reserve(
                    changes =
                        listOf(
                            GoalChangeInput(GoalChangeValue.WeeklyFrequency(3)),
                            GoalChangeInput(GoalChangeValue.WeeklyFrequency(9)),
                        ),
                    cancelIds = before.map { it.id },
                    effectiveOn = nextMonday,
                )

            val error = repository.apply(failing).errorOrNull()

            assertTrue(error is DomainError.Validation)
            assertEquals(before, repository.observe().first().pending)
        }

    @Test
    fun `취소 뒤 첫 예약에서 실패해도 취소를 되돌린다`() =
        runTest {
            given()
            repository.apply(plan(distanceEdit))
            val before = repository.observe().first().pending
            val failing =
                GoalChangePlan.Reserve(
                    changes = listOf(GoalChangeInput(GoalChangeValue.WeeklyFrequency(9))),
                    cancelIds = before.map { it.id },
                    effectiveOn = nextMonday,
                )

            assertTrue(repository.apply(failing).errorOrNull() is DomainError.Validation)
            assertEquals(before, repository.observe().first().pending)
        }

    @Test
    fun `DB 쓰기가 실패해도 앞서 한 취소를 되돌린다`() =
        runTest {
            given()
            repository.apply(plan(distanceEdit))
            val before = repository.observe().first().pending
            val outboxBefore = account.outbox().size
            // 취소의 outbox는 통과시키고 다음 예약의 outbox insert에서 SQLite 오류를 낸다.
            account.failOn("outbox", condition = "(SELECT count(*) FROM outbox) >= ${outboxBefore + 1}")
            val next =
                GoalChangePlan.Reserve(
                    changes = listOf(GoalChangeInput(GoalChangeValue.WeeklyFrequency(3))),
                    cancelIds = listOf(before.first().id),
                    effectiveOn = nextMonday,
                )

            assertTrue(repository.apply(next).errorOrNull() is DomainError.Unavailable)
            account.clearFailures("outbox")
            assertEquals(before, repository.observe().first().pending)
            assertEquals(outboxBefore, account.outbox().size)
        }

    @Test
    fun `예약으로 표현할 수 없는 변경은 아무것도 쓰지 않는다`() =
        runTest {
            given()

            val result = repository.apply(plan(GoalEdit(Axis.DISTANCE, GoalInput(), weeklyFrequency = 2)))

            assertEquals(DomainError.Validation(GoalChangePlanner.GOAL_REQUIRED_WITH_STAGE, "goal"), result.errorOrNull())
            assertTrue(
                repository
                    .observe()
                    .first()
                    .pending
                    .isEmpty(),
            )
            assertTrue(account.outbox().isEmpty())
        }

    @Test
    fun `예약을 취소하면 대기 목록에서 빠진다`() =
        runTest {
            given()
            repository.apply(plan(distanceEdit))
            val axis =
                repository
                    .observe()
                    .first()
                    .pending
                    .single { it.field == GoalChangeField.AXIS }

            assertEquals(Unit, repository.cancel(axis.id).getOrNull())

            val stored =
                account.db
                    .goalChangeReservationDao()
                    .get(axis.id.toString())!!
                    .toDomain()
                    .getOrNull()!!
            assertEquals(GoalChangeStatus.CANCELLED, stored.status)
            assertEquals(
                listOf(GoalChangeField.GOAL),
                repository
                    .observe()
                    .first()
                    .pending
                    .map { it.field },
            )
        }

    @Test
    fun `측정 기록이 없으면 마지막 유효 측정은 없다`() =
        runTest {
            given()

            assertNull(repository.observe().first().lastValidMeasurement)
        }

    @Ignore("001 T153: 지금은 주간 빈도가 있으면 스테이지 전에도 직접 PATCH를 RESERVATION_REQUIRED로 막는다")
    @Test
    fun `스테이지가 없으면 축·목표·주간 빈도를 바로 바꾼다`() =
        runTest {
            given(withStage = false)

            assertEquals(Unit, repository.apply(plan(distanceEdit.copy(weeklyFrequency = 3))).getOrNull())

            val profile = storedProfile()
            assertEquals(Axis.DISTANCE, profile.axis)
            assertEquals(3, profile.weeklyFrequency)
            assertTrue(
                repository
                    .observe()
                    .first()
                    .pending
                    .isEmpty(),
            )
        }
}
