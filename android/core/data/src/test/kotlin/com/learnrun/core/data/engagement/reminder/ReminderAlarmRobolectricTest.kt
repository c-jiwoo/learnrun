package com.learnrun.core.data.engagement.reminder

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.auth.StoredAccountOpener
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.engagement.room.ReminderLogEntity
import com.learnrun.core.domain.engagement.LookbackItem
import com.learnrun.core.domain.engagement.NotificationSettings
import com.learnrun.core.domain.engagement.ReminderLog
import com.learnrun.core.domain.engagement.ReminderOutcome
import com.learnrun.core.domain.engagement.RescheduleReason
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.stage.RunKindOfDay
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Optional
import java.util.UUID

// T050: 정확한 알람 허용 여부에 따른 예약, PendingIntent 하나, 같은 날 두 번 울림, 부팅 뒤 재예약, 알림 탭 이동(research R7·R10, FR-018).
// S15P31E104-431: 화면 없이 receiver만 뜬 프로세스(계정 DB 닫힘)에서 부팅 재예약·알람 수신, 로그아웃 상태.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReminderAlarmRobolectricTest {
    private val zone = ZoneId.of("Asia/Seoul")
    private val wednesday = LocalDate.parse("2026-10-21")
    private val owner = Id(UUID.fromString("11111111-1111-4111-8111-111111111111"))
    private val device = Id(UUID.fromString("22222222-2222-4222-8222-222222222222"))
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val clock = FixedClock(at(wednesday, 6, 0), zone)
    private val environment = FakeEnvironment()
    private lateinit var databases: UserDatabaseProvider
    private lateinit var scheduler: AlarmReminderScheduler
    private lateinit var handler: ReminderAlarmHandler
    private lateinit var rescheduler: SystemEventRescheduler

    // 토큰이 남아 있으면(로그인 상태) 그 계정 DB를 연다. AuthRepositoryImpl.openStoredAccount와 같은 판단이다.
    private var loggedIn = true
    private val accounts =
        Optional.of(
            StoredAccountOpener {
                if (loggedIn) databases.open(owner)
                loggedIn
            },
        )
    private val alarms = shadowOf(context.getSystemService(AlarmManager::class.java))

    @Before
    fun setUp() =
        runBlocking {
            databases = UserDatabaseProvider(context)
            databases.open(owner)
            scheduler = AlarmReminderScheduler(context, databases, environment, clock)
            handler = ReminderAlarmHandler(accounts, environment, ReminderNotifications(context), scheduler, clock)
            rescheduler = SystemEventRescheduler(accounts, scheduler)
        }

    @After
    fun tearDown() =
        runBlocking {
            ShadowAlarmManager.setCanScheduleExactAlarms(true)
            databases.delete(owner)
        }

    @Test
    fun `정확한 알람이 허용되면 정확하게, 거부되면 부정확하게 하나만 건다`() =
        runBlocking {
            ShadowAlarmManager.setCanScheduleExactAlarms(true)
            scheduler.reschedule(RescheduleReason.SETTINGS_SAVED)
            scheduler.reschedule(RescheduleReason.APP_FOREGROUND)

            assertEquals(1, alarms.scheduledAlarms.size)
            assertEquals(at(wednesday, 7, 0).toEpochMilli(), alarms.scheduledAlarms.single().triggerAtTime)
            assertEquals(true, schedule()!!.exact)

            ShadowAlarmManager.setCanScheduleExactAlarms(false)
            scheduler.reschedule(RescheduleReason.EXACT_ALARM_PERMISSION_CHANGED)

            assertEquals(1, alarms.scheduledAlarms.size)
            assertEquals(false, schedule()!!.exact)
        }

    @Test
    fun `꺼지면 예약을 지운다`() =
        runBlocking {
            scheduler.reschedule(RescheduleReason.SETTINGS_SAVED)
            environment.settings = environment.settings.copy(enabled = false)

            scheduler.reschedule(RescheduleReason.SETTINGS_SAVED)

            assertEquals(0, alarms.scheduledAlarms.size)
            assertEquals(com.learnrun.core.domain.engagement.ReminderBlockedReason.DISABLED, schedule()!!.blockedReason)
        }

    @Test
    fun `같은 날 두 번 울리면 두 번째는 이미 보냄으로 남고 알림은 한 번이다`() =
        runBlocking {
            val scheduledFor = at(wednesday, 7, 0)
            clock.advance(Duration.ofHours(1))

            assertEquals(ReminderOutcome.SENT, handler.handle(scheduledFor, exact = true))
            clock.advance(Duration.ofMinutes(5))
            assertEquals(ReminderOutcome.SKIPPED_ALREADY_SENT, handler.handle(scheduledFor, exact = true))

            assertEquals(2, environment.logs.size)
            assertTrue(environment.logs[0].firedAt != environment.logs[1].firedAt)
            assertEquals(1, shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications.size)
        }

    @Test
    fun `알림은 005 시작 화면을 열고 돌아보기가 있어도 action이 없다`() =
        runBlocking {
            environment.lookback = LookbackItem(wednesday.minusMonths(1), emptyList(), 3_200.0, 1_200_000, "한 달 전 오늘은 3.2km를 20분 달렸어요")
            clock.advance(Duration.ofHours(1))

            handler.handle(at(wednesday, 7, 0), exact = true)

            val notification = shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications.single()
            assertEquals(0, notification.actions?.size ?: 0)
            val shadowNotification = shadowOf(notification)
            assertEquals(context.applicationInfo.loadLabel(context.packageManager), shadowNotification.contentTitle)
            assertEquals("오늘은 기록 유지 러닝 날이에요", shadowNotification.contentText)
            assertEquals("오늘은 기록 유지 러닝 날이에요\n한 달 전 오늘은 3.2km를 20분 달렸어요", shadowNotification.bigText)
            val opened = shadowOf(notification.contentIntent).savedIntent
            assertEquals(true, opened.getBooleanExtra(ReminderNotifications.EXTRA_OPEN_PRERUN, false))
            assertEquals(true, environment.logs.single().lookbackIncluded)
        }

    @Test
    fun `부팅 뒤에는 그날 알림 없이 다음 선택 요일로 다시 건다`() =
        runBlocking {
            // 06:50에 꺼졌다가 08:10에 켜졌다. 수요일 07:00은 이미 지났다.
            clock.advance(Duration.ofMinutes(130))

            assertEquals(RescheduleReason.BOOT, RescheduleReceiver.reasonOf(Intent.ACTION_BOOT_COMPLETED))
            scheduler.reschedule(RescheduleReason.BOOT)

            assertEquals(at(wednesday.plusDays(2), 7, 0).toEpochMilli(), alarms.scheduledAlarms.single().triggerAtTime)
            assertTrue(environment.logs.isEmpty())
        }

    @Test
    fun `계정 DB가 닫힌 채 부팅 broadcast를 받으면 마지막 로그인 계정 DB를 열고 다음 선택 요일로 다시 건다`() =
        runBlocking {
            // 재부팅 직후 receiver만 뜬 프로세스. 화면이 resumeSession을 부르지 않아 계정 DB가 닫혀 있다.
            databases.lock()
            clock.advance(Duration.ofMinutes(130))

            rescheduler.reschedule(RescheduleReason.BOOT)

            assertEquals(owner, databases.currentUserId())
            val friday = at(wednesday.plusDays(2), 7, 0)
            assertEquals(friday.toEpochMilli(), alarms.scheduledAlarms.single().triggerAtTime)
            assertEquals(friday, schedule()!!.scheduledFor)
        }

    @Test
    fun `앱 프로세스 없이 알람이 울리면 계정 DB를 열고 알림을 판정해 reminder_logs에 남긴다`() =
        runBlocking {
            databases.lock()
            clock.advance(Duration.ofHours(1))

            assertEquals(ReminderOutcome.SENT, handler.handle(at(wednesday, 7, 0), exact = true))

            assertEquals(1, shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications.size)
            val logged = databases.require().reminderDao().logsOn(owner.toString(), wednesday)
            assertEquals(ReminderOutcome.SENT, logged.single().outcome)
            // 다음 알람(금요일 07:00)도 다시 걸었다.
            assertEquals(at(wednesday.plusDays(2), 7, 0).toEpochMilli(), alarms.scheduledAlarms.single().triggerAtTime)
        }

    @Test
    fun `로그아웃 상태면 부팅·알람을 받아도 계정 DB를 열지 않고 알림·예약·기록이 없다`() =
        runBlocking {
            loggedIn = false
            databases.lock()
            clock.advance(Duration.ofHours(1))

            rescheduler.reschedule(RescheduleReason.BOOT)
            assertEquals(ReminderOutcome.SKIPPED_NOT_ACTIVE, handler.handle(at(wednesday, 7, 0), exact = true))

            assertNull(databases.current.value)
            assertTrue(alarms.scheduledAlarms.isEmpty())
            assertTrue(shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications.isEmpty())
            assertTrue(environment.logs.isEmpty())
        }

    private suspend fun schedule() =
        databases.current.value!!
            .database
            .reminderDao()
            .schedule(owner.toString())

    private fun at(
        date: LocalDate,
        hour: Int,
        minute: Int,
    ): Instant = LocalDateTime.of(date, LocalTime.of(hour, minute)).atZone(zone).toInstant()

    /**
     * 월·수·금 07:00 켜짐, 권한·스테이지 있음, 이번 주 1/3. 발송하면 lastSentOn을 올린다.
     * DefaultReminderEnvironment처럼 계정 DB가 닫혀 있으면 설정이 없고, 기록은 열린 계정 DB의 reminder_logs에도 남긴다.
     */
    private inner class FakeEnvironment : ReminderEnvironment {
        var settings = NotificationSettings(owner, true, LocalTime.of(7, 0), setOf(1, 3, 5), device, null)
        var lookback: LookbackItem? = null
        val logs = mutableListOf<ReminderLog>()

        override suspend fun settings(): NotificationSettings? = settings.takeIf { databases.current.value != null }

        override suspend fun deviceId(): Id = device

        override suspend fun notificationsAllowed(): Boolean = true

        override suspend fun hasStage(): Boolean = true

        override suspend fun weekProgress(): Pair<Int, Int?> = 1 to 3

        override suspend fun ranOn(date: LocalDate): Boolean = false

        override suspend fun kindOf(date: LocalDate): RunKindOfDay = RunKindOfDay.MAINTENANCE

        override suspend fun lookback(date: LocalDate): LookbackItem? = lookback

        override suspend fun record(log: ReminderLog) {
            logs += log
            databases.current.value?.database?.reminderDao()?.insertLog(
                ReminderLogEntity(
                    userId = log.userId.toString(),
                    deviceId = log.deviceId.toString(),
                    localDate = log.localDate,
                    scheduledFor = log.scheduledFor,
                    firedAt = log.firedAt,
                    postedAt = log.postedAt,
                    outcome = log.outcome,
                    runKindShown = log.runKindShown,
                    lookbackIncluded = log.lookbackIncluded,
                    exact = log.exact,
                    synced = false,
                ),
            )
            if (log.postedAt != null) settings = settings.copy(lastSentOn = log.localDate)
        }
    }
}
