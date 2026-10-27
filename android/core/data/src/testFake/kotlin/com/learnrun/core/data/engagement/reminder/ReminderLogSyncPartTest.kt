package com.learnrun.core.data.engagement.reminder

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.engagement.FakeEngagementApi
import com.learnrun.core.data.engagement.room.NotificationSettingsEntity
import com.learnrun.core.data.engagement.room.ReminderLogEntity
import com.learnrun.core.domain.engagement.ReminderOutcome
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.stage.RunKindOfDay
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

// T059: 알람 결과 기록을 올리고 보낸 행은 다시 보내지 않으며, 서버 lastSentOn이 늦으면 받는다(research R9·R14).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReminderLogSyncPartTest {
    private val now = Instant.parse("2026-10-21T22:00:00Z")
    private val owner = Id(UUID.fromString("11111111-1111-4111-8111-111111111111"))
    private val device = UUID.fromString("22222222-2222-4222-8222-222222222222")
    private val api = FakeEngagementApi(FixedClock(now, ZoneId.of("Asia/Seoul")))
    private lateinit var db: LearnRunDatabase

    @Before
    fun setUp() {
        db =
            Room
                .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), LearnRunDatabase::class.java)
                .allowMainThreadQueries()
                .build()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `보낸 기록은 synced로 바꾸고 서버 lastSentOn을 받는다`() =
        runTest {
            db.notificationSettingsDao().upsert(NotificationSettingsEntity(owner.toString(), true, device.toString(), null, 1, now, null))
            val date = LocalDate.parse("2026-10-22")
            db.reminderDao().insertLog(log(date, now, ReminderOutcome.SENT))
            db.reminderDao().insertLog(log(date, now.plusSeconds(300), ReminderOutcome.SKIPPED_ALREADY_SENT))

            val part = ReminderLogSyncPart(api)
            part.sync(db, owner)
            part.sync(db, owner)

            assertEquals(0, db.reminderDao().unsyncedLogs(owner.toString(), 10).size)
            assertEquals(date, db.notificationSettingsDao().get(owner.toString())!!.lastSentOn)
        }

    private fun log(
        date: LocalDate,
        firedAt: Instant,
        outcome: ReminderOutcome,
    ) = ReminderLogEntity(
        userId = owner.toString(),
        deviceId = device.toString(),
        localDate = date,
        scheduledFor = now,
        firedAt = firedAt,
        postedAt = if (outcome == ReminderOutcome.SENT) firedAt else null,
        outcome = outcome,
        runKindShown = if (outcome == ReminderOutcome.SENT) RunKindOfDay.MAINTENANCE else null,
        lookbackIncluded = false,
        exact = true,
        synced = false,
    )
}
