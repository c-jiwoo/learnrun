package com.learnrun.core.data.engagement

import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.engagement.reminder.ReminderEnvironment
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.engagement.EngagementValidationCodes
import com.learnrun.core.domain.engagement.LookbackItem
import com.learnrun.core.domain.engagement.NotificationSettings
import com.learnrun.core.domain.engagement.ReminderLog
import com.learnrun.core.domain.engagement.ReminderScheduler
import com.learnrun.core.domain.engagement.RescheduleReason
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.core.domain.port.SyncPhase
import com.learnrun.core.domain.port.SyncReason
import com.learnrun.core.domain.port.SyncStatus
import com.learnrun.core.domain.stage.RunKindOfDay
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

// T061: 켜려면 시간·요일이 있어야 하고(FR-021), 저장한 기기가 알림 기기다(FR-026). 저장 뒤 다시 예약하고, 서버 설정을 받아 다른 기기가 알림 기기면 예약을 지운다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NotificationSettingsRepositoryTest {
    private val owner = Id(UUID.fromString("11111111-1111-4111-8111-111111111111"))
    private val device = Id(UUID.fromString("22222222-2222-4222-8222-222222222222"))
    private val clock = FixedClock(Instant.parse("2026-10-19T23:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val api = FakeEngagementApi(clock)
    private val scheduler = RecordingScheduler()
    private val sync = RecordingSync()
    private lateinit var databases: UserDatabaseProvider
    private lateinit var repository: DefaultNotificationSettingsRepository

    @Before
    fun setUp() =
        runBlocking {
            databases = UserDatabaseProvider(ApplicationProvider.getApplicationContext())
            val db = databases.open(owner)
            db.userProfileDao().upsert(UserProfile.initial(owner).toEntity(revision = 1, updatedAt = clock.now()))
            repository = DefaultNotificationSettingsRepository(databases, api, scheduler, Environment(), sync, exactAlarms = { true })
        }

    @After
    fun tearDown() = runBlocking { databases.delete(owner) }

    @Test
    fun `켜는데 요일이 없거나 시간이 없으면 저장하지 않는다`() =
        runBlocking {
            assertEquals(
                DomainResult.Failure(DomainError.Validation(EngagementValidationCodes.DAYS_REQUIRED, "days")),
                repository.save(enabled = true, time = LocalTime.of(19, 0), days = emptySet()),
            )
            assertEquals(
                DomainResult.Failure(DomainError.Validation(EngagementValidationCodes.TIME_REQUIRED, "time")),
                repository.save(enabled = true, time = null, days = setOf(2)),
            )
            assertEquals(null, db().notificationSettingsDao().get(owner.toString()))
            assertTrue(scheduler.calls.isEmpty())
        }

    @Test
    fun `저장하면 프로필 시간 요일과 켜짐 알림 기기를 함께 남기고 다시 예약한다`() =
        runBlocking {
            assertEquals(DomainResult.Success(Unit), repository.save(enabled = true, time = LocalTime.of(19, 0), days = setOf(2, 4, 6)))

            val profile = db().userProfileDao().get(owner.toString())!!
            val row = db().notificationSettingsDao().get(owner.toString())!!
            assertEquals(LocalTime.of(19, 0), profile.notificationTime)
            assertEquals(setOf(2, 4, 6), profile.notificationDays)
            assertEquals(true, row.enabled)
            assertEquals(device.toString(), row.notificationDeviceId)
            assertTrue(row.pendingMutationId != null)
            assertEquals(listOf(RescheduleReason.SETTINGS_SAVED), scheduler.calls)
            assertEquals(listOf(SyncReason.LOCAL_CHANGE), sync.reasons)
        }

    @Test
    fun `끄면 시간 요일은 그대로 두고 꺼짐만 저장한다`() =
        runBlocking {
            repository.save(enabled = true, time = LocalTime.of(19, 0), days = setOf(2, 4, 6))
            repository.save(enabled = false, time = LocalTime.of(19, 0), days = setOf(2, 4, 6))

            assertEquals(false, db().notificationSettingsDao().get(owner.toString())!!.enabled)
            assertEquals(setOf(2, 4, 6), db().userProfileDao().get(owner.toString())!!.notificationDays)
        }

    @Test
    fun `요일 없이 끈 채로 저장하면 프로필 시간도 비운다`() =
        runBlocking {
            repository.save(enabled = false, time = LocalTime.of(7, 0), days = emptySet())

            assertEquals(null, db().userProfileDao().get(owner.toString())!!.notificationTime)
        }

    @Test
    fun `보낸 뒤 다른 기기가 저장하면 서버 설정을 받아 이 기기 예약을 지운다`() =
        runBlocking {
            repository.save(enabled = true, time = LocalTime.of(19, 0), days = setOf(2, 4, 6))
            val part = NotificationSettingsSyncPart(api, repository)
            part.sync(db(), owner)
            assertEquals(null, db().notificationSettingsDao().get(owner.toString())!!.pendingMutationId)

            api.saveFromOtherDevice()
            scheduler.calls.clear()
            repository.refreshFromServer()

            val row = db().notificationSettingsDao().get(owner.toString())!!
            assertTrue(row.notificationDeviceId != device.toString())
            assertEquals(listOf(RescheduleReason.SETTINGS_REFRESHED), scheduler.calls)
        }

    private fun db() = databases.current.value!!.database

    private inner class Environment : ReminderEnvironment {
        override suspend fun settings(): NotificationSettings? = null

        override suspend fun deviceId(): Id = device

        override suspend fun notificationsAllowed(): Boolean = true

        override suspend fun hasStage(): Boolean = true

        override suspend fun weekProgress(): Pair<Int, Int?> = 0 to 3

        override suspend fun ranOn(date: LocalDate): Boolean = false

        override suspend fun kindOf(date: LocalDate): RunKindOfDay = RunKindOfDay.MAINTENANCE

        override suspend fun lookback(date: LocalDate): LookbackItem? = null

        override suspend fun record(log: ReminderLog) = Unit
    }

    private class RecordingScheduler : ReminderScheduler {
        val calls = mutableListOf<RescheduleReason>()

        override suspend fun reschedule(reason: RescheduleReason) {
            calls += reason
        }

        override suspend fun cancelAll() = Unit
    }

    private class RecordingSync : SyncCoordinator {
        val reasons = mutableListOf<SyncReason>()

        override fun requestSync(reason: SyncReason) {
            reasons += reason
        }

        override fun observeStatus(): Flow<SyncStatus> = flowOf(SyncStatus(SyncPhase.IDLE, 0, null, null))
    }
}
