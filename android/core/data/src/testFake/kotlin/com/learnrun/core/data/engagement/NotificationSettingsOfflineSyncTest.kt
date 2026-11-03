package com.learnrun.core.data.engagement

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.engagement.reminder.ReminderEnvironment
import com.learnrun.core.data.network.FakeFoundationApi
import com.learnrun.core.data.repository.ProfileRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.data.sync.SessionRefresher
import com.learnrun.core.data.sync.SyncBackoff
import com.learnrun.core.data.sync.SyncCoordinatorImpl
import com.learnrun.core.data.sync.SyncScheduler
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.engagement.LookbackItem
import com.learnrun.core.domain.engagement.NotificationSettings
import com.learnrun.core.domain.engagement.ReminderLog
import com.learnrun.core.domain.engagement.ReminderScheduler
import com.learnrun.core.domain.engagement.RescheduleReason
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.core.domain.port.SyncPhase
import com.learnrun.core.domain.port.SyncReason
import com.learnrun.core.domain.port.SyncStatus
import com.learnrun.core.domain.stage.RunKindOfDay
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import kotlin.random.Random

/**
 * S15P31E104-418(002 quickstart 6-3): 오프라인 온보딩에서 켠 알림이 복구 동기화 뒤에도 켜져 있어야 한다.
 * 001 profile 변경이 먼저 올라가고 그 응답이 Room 프로필을 덮어써도, 012가 아직 보내지 않은 알림 시간·요일은 지켜야 한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NotificationSettingsOfflineSyncTest {
    private val clock = FixedClock(RunFixtures.START, RunFixtures.SEOUL)
    private val device = Id(UUID.fromString("22222222-2222-4222-8222-222222222222"))
    private val engagement = FakeEngagementApi(clock)
    private lateinit var account: TestAccount
    private lateinit var foundation: FakeFoundationApi
    private lateinit var profiles: ProfileRepositoryImpl
    private lateinit var settings: DefaultNotificationSettingsRepository

    @Before
    fun setUp() {
        account = TestAccount.open()
        foundation = FakeFoundationApi(clock, userId = account.userId.value)
        profiles = ProfileRepositoryImpl(account.databases, OutboxWriter(SeededIdGenerator(42)), clock, SeededIdGenerator(43))
        settings =
            DefaultNotificationSettingsRepository(account.databases, engagement, NoScheduler, Environment(), NoSync, exactAlarms = { true })
    }

    @After
    fun tearDown() = account.close()

    @Test
    fun `오프라인 온보딩에서 켠 알림은 프로필 응답을 받은 뒤에도 켜진 채 서버에 저장된다`() =
        runTest {
            // 비행기 모드: 온보딩 답(주간 빈도)이 profile outbox에 쌓이고, 마지막 알림 안내에서 켠 값이 저장된다.
            profiles.patch(ProfilePatch(weeklyFrequency = Patch.Set(3)))
            assertEquals(
                DomainResult.Success(Unit),
                settings.save(enabled = true, time = LocalTime.of(7, 0), days = setOf(1, 2, 3, 4, 5, 6, 7)),
            )

            coordinator().syncNow()

            val server = engagement.getNotificationSettings().body()!!
            assertEquals(true, server.enabled)
            assertEquals(LocalTime.of(7, 0), server.notificationTime)
            assertEquals(listOf(1, 2, 3, 4, 5, 6, 7), server.notificationDays)
            val db = account.db
            val profile = db.userProfileDao().get(account.userId.toString())!!
            assertEquals(LocalTime.of(7, 0), profile.notificationTime)
            assertEquals(setOf(1, 2, 3, 4, 5, 6, 7), profile.notificationDays)
            assertEquals(3, profile.weeklyFrequency)
            val row = db.notificationSettingsDao().get(account.userId.toString())!!
            assertEquals(true, row.enabled)
            assertEquals(null, row.pendingMutationId)
            assertTrue(account.outbox().isEmpty())
        }

    private fun coordinator() =
        SyncCoordinatorImpl(
            databases = account.databases,
            api = foundation,
            sessionRefresher = SessionRefresher { false },
            scheduler = NoSyncScheduler,
            clock = clock,
            scope = CoroutineScope(SupervisorJob()),
            backoff = SyncBackoff(random = Random(1)),
            afterPassSteps = setOf(EngagementSyncStep(setOf(NotificationSettingsSyncPart(engagement, settings)))),
        )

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

    private object NoScheduler : ReminderScheduler {
        override suspend fun reschedule(reason: RescheduleReason) = Unit

        override suspend fun cancelAll() = Unit
    }

    private object NoSync : SyncCoordinator {
        override fun requestSync(reason: SyncReason) = Unit

        override fun observeStatus(): Flow<SyncStatus> = flowOf(SyncStatus(SyncPhase.IDLE, 0, null, null))
    }

    private object NoSyncScheduler : SyncScheduler {
        override fun enqueue(
            userId: Id,
            delay: Duration,
        ) = Unit

        override fun cancel(userId: Id) = Unit
    }
}
