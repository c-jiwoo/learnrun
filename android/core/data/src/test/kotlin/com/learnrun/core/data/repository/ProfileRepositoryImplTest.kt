package com.learnrun.core.data.repository

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.GoalChangeField
import com.learnrun.core.domain.model.GoalChangeStatus
import com.learnrun.core.domain.model.GoalChangeValue
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.GoalChangeInput
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.LocalDate
import java.util.UUID

// T043. RunFixtures.START(2026-10-19)는 서울 기준 월요일이다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ProfileRepositoryImplTest {
    private val clock = FixedClock(RunFixtures.START, RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(46)
    private lateinit var account: TestAccount
    private lateinit var repository: ProfileRepositoryImpl

    @Before
    fun setUp() {
        account = TestAccount.open()
        repository = ProfileRepositoryImpl(account.databases, OutboxWriter(ids), clock, ids)
    }

    @After
    fun tearDown() = account.close()

    private val onboarded =
        ProfilePatch(
            axis = Patch.Set(Axis.DURATION),
            goal = Patch.Set(Goal(Axis.DURATION, durationMs = 1_800_000)),
            weeklyFrequency = Patch.Set(3),
        )

    private val stage =
        StageState(
            userId = RunFixtures.USER_ID,
            currentStageNumber = 1,
            reachedAt = RunFixtures.START,
            axis = Axis.DURATION,
            maintenanceGoal = Goal(Axis.DURATION, durationMs = 600_000),
            challengeGoal = Goal(Axis.DURATION, durationMs = 900_000),
            targetPace = PaceRange(360.0, 480.0),
            ladderId = Id(UUID.fromString("00000000-0000-4000-8000-000000000001")),
            firstStageNumber = 1,
            firstStageGoal = Goal(Axis.DURATION, durationMs = 600_000),
            assessmentId = Id(UUID.fromString("00000000-0000-4000-8000-000000000002")),
            weeklyCompletedRuns = 0,
            belongingWeek = LocalDate.of(2026, 10, 19),
        )

    private suspend fun reservations() =
        account.db
            .goalChangeReservationDao()
            .observeAll(account.userId.toString())
            .first()

    @Test
    fun `즉시 적용 필드는 바로 바꾸고 profile outbox를 남긴다`() =
        runTest {
            val result =
                repository.patch(
                    ProfilePatch(currentWeightKg = Patch.Set(61.5), weeklyReportNotificationReceive = Patch.Set(false)),
                )

            assertEquals(61.5, result.getOrNull()!!.currentWeightKg!!, 0.0)
            val profile = repository.observe().first()
            assertEquals(61.5, profile.currentWeightKg!!, 0.0)
            assertEquals(false, profile.weeklyReportNotificationReceive)
            val row = account.outbox().single()
            assertEquals(OutboxKind.PROFILE, row.kind)
            assertTrue(row.payload.contains("\"currentWeightKg\":61.5"))
            // 보내지 않은 필드는 PATCH 본문에 넣지 않는다.
            assertTrue(!row.payload.contains("nickname"))
        }

    @Test
    fun `워치 연결 여부는 온보딩 뒤에도 바로 바꾸고 profile outbox로 보낸다`() =
        runTest {
            repository.patch(ProfilePatch(weeklyFrequency = Patch.Set(3)))

            val result = repository.patch(ProfilePatch(watchConnected = Patch.Set(true)))

            assertEquals(true, result.getOrNull()!!.watchConnected)
            assertEquals(true, repository.observe().first().watchConnected)
            assertTrue(account.outbox().any { it.payload.contains("\"watchConnected\":true") })
        }

    @Test
    fun `스테이지가 없으면 온보딩 뒤에도 축·목표·주간 빈도를 바로 바꾼다`() =
        runTest {
            repository.patch(onboarded)

            val result =
                repository.patch(
                    ProfilePatch(
                        axis = Patch.Set(Axis.DISTANCE),
                        goal = Patch.Set(Goal(Axis.DISTANCE, distanceMeters = 3_000.0)),
                        weeklyFrequency = Patch.Set(4),
                    ),
                )

            val profile = result.getOrNull()!!
            assertEquals(Axis.DISTANCE, profile.axis)
            assertEquals(4, profile.weeklyFrequency)
        }

    @Test
    fun `스테이지가 있으면 주간 빈도 직접 변경만 RESERVATION_REQUIRED로 거절한다`() =
        runTest {
            repository.patch(onboarded)
            account.db.stageDao().upsertStage(stage.toEntity())

            val frequency = repository.patch(ProfilePatch(weeklyFrequency = Patch.Set(4)))
            val goal = repository.patch(ProfilePatch(goal = Patch.Set(Goal(Axis.DURATION, durationMs = 2_400_000))))
            val axis =
                repository.patch(
                    ProfilePatch(axis = Patch.Set(Axis.DISTANCE), goal = Patch.Set(Goal(Axis.DISTANCE, distanceMeters = 3_000.0))),
                )

            assertEquals(
                DomainResult.Failure(DomainError.Validation(ProfileRepositoryImpl.RESERVATION_REQUIRED, "weeklyFrequency")),
                frequency,
            )
            assertTrue(goal is DomainResult.Success)
            assertTrue(axis is DomainResult.Success)
            val profile = repository.observe().first()
            assertEquals(Axis.DISTANCE, profile.axis)
            assertEquals(3, profile.weeklyFrequency)
        }

    @Test
    fun `목표 변경 예약은 다음 주 월요일에 적용되고 같은 항목을 다시 바꾸면 이전 예약을 취소한다`() =
        runTest {
            repository.patch(ProfilePatch(weeklyFrequency = Patch.Set(3)))

            val first = repository.reserveChange(GoalChangeInput(GoalChangeValue.WeeklyFrequency(4))).getOrNull()!!
            clock.advance(Duration.ofHours(1))
            val second = repository.reserveChange(GoalChangeInput(GoalChangeValue.WeeklyFrequency(5))).getOrNull()!!

            // 오늘이 월요일이어도 다음 월요일이다.
            assertEquals(LocalDate.of(2026, 10, 26), first.effectiveOn)
            assertEquals(GoalChangeValue.WeeklyFrequency(3), second.previousValue)
            val stored = reservations().associateBy { it.id }
            assertEquals(GoalChangeStatus.CANCELLED, stored.getValue(first.id.toString()).status)
            assertNotNull(stored.getValue(first.id.toString()).cancelledAt)
            assertEquals(GoalChangeStatus.PENDING, stored.getValue(second.id.toString()).status)
            assertEquals(GoalChangeField.WEEKLY_FREQUENCY, stored.getValue(second.id.toString()).field)
            // 예약은 기반 상태 동기화로 보낸다.
            assertEquals(listOf(OutboxKind.PROFILE, OutboxKind.FOUNDATION, OutboxKind.FOUNDATION), account.outbox().map { it.kind })
            // 적용 전에는 프로필이 그대로다.
            assertEquals(3, repository.observe().first().weeklyFrequency)
        }

    @Test
    fun `예약을 취소하면 CANCELLED가 되고 다시 취소할 수 없다`() =
        runTest {
            repository.patch(ProfilePatch(weeklyFrequency = Patch.Set(3)))
            val reservation = repository.reserveChange(GoalChangeInput(GoalChangeValue.WeeklyFrequency(4))).getOrNull()!!

            assertEquals(DomainResult.Success(Unit), repository.cancelChange(reservation.id))

            assertEquals(GoalChangeStatus.CANCELLED, reservations().single().status)
            assertTrue(repository.cancelChange(reservation.id) is DomainResult.Failure)
        }

    @Test
    fun `적용일 월요일이 되면 대기 예약을 프로필에 반영한다`() =
        runTest {
            repository.patch(ProfilePatch(weeklyFrequency = Patch.Set(3)))
            repository.reserveChange(GoalChangeInput(GoalChangeValue.WeeklyFrequency(4)))

            assertEquals(emptyList<Any>(), repository.applyDueChanges().getOrNull())
            clock.advance(Duration.ofDays(7))
            val applied = repository.applyDueChanges().getOrNull()!!

            assertEquals(1, applied.size)
            assertEquals(4, repository.observe().first().weeklyFrequency)
            assertEquals(GoalChangeStatus.APPLIED, reservations().single().status)
        }
}
