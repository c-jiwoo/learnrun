package com.learnrun.core.data.engagement

import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

class FakeEngagementApiTest {
    private val now = Instant.parse("2026-10-21T00:00:00Z")
    private val api = FakeEngagementApi(FixedClock(now, ZoneId.of("Asia/Seoul")))
    private val device = UUID.randomUUID()

    @Test
    fun `저장한 적이 없으면 꺼짐 기본값을 돌려준다`() =
        runTest {
            val settings = api.getNotificationSettings().body()!!
            assertEquals(false, settings.enabled)
            assertEquals(null, settings.notificationTime)
            assertEquals(emptyList<Int>(), settings.notificationDays)
            assertEquals(0, settings.revision)
        }

    @Test
    fun `요일 없이 켜면 422 DAYS_REQUIRED이고 저장한 기기가 알림 기기다`() =
        runTest {
            val rejected = api.putNotificationSettings(put(enabled = true, days = emptyList()))
            assertEquals(422, rejected.code())
            assertTrue(rejected.errorBody()!!.string().contains("DAYS_REQUIRED"))

            val saved = api.putNotificationSettings(put(enabled = true, days = listOf(4, 2, 6))).body()!!
            assertEquals(listOf(2, 4, 6), saved.notificationDays)
            assertEquals(device, saved.notificationDeviceId)

            api.saveFromOtherDevice()
            assertNotEquals(device, api.getNotificationSettings().body()!!.notificationDeviceId)
        }

    @Test
    fun `주 결과는 success OR와 completedCount max로 합치고 FINAL은 잠근다`() =
        runTest {
            val week = LocalDate.parse("2026-10-12")
            api.syncStreakWeeks(batch(week(week, completed = 3, success = true, state = "EVALUATED"), best = 2))
            val merged = api.syncStreakWeeks(batch(week(week, completed = 2, success = false, state = "FINAL"), best = 1)).body()!!
            val stored = merged.results.single().stored!!
            assertEquals(true, stored.success)
            assertEquals(3, stored.completedCount)
            assertEquals("FINAL", stored.state)
            assertEquals(2, merged.bestStreak)

            val locked = api.syncStreakWeeks(batch(week(week, completed = 5, success = true, state = "FINAL"), best = 0)).body()!!
            assertEquals("FINAL_LOCKED", locked.results.single().outcome)
        }

    @Test
    fun `같은 PK 발송 기록은 한 번만 받고 SENT면 lastSentOn을 올린다`() =
        runTest {
            val log =
                ReminderLogDto(device, LocalDate.parse("2026-10-21"), now, now, now, "SENT", "MAINTENANCE", false, true)
            assertEquals(1, api.syncReminderLogs(ReminderLogBatchDto(UUID.randomUUID(), listOf(log))).body()!!.accepted)
            val again = api.syncReminderLogs(ReminderLogBatchDto(UUID.randomUUID(), listOf(log))).body()!!
            assertEquals(0, again.accepted)
            assertEquals(LocalDate.parse("2026-10-21"), again.lastSentOn)
        }

    private fun put(
        enabled: Boolean,
        days: List<Int>,
    ) = NotificationSettingsPutDto(UUID.randomUUID(), enabled, LocalTime.of(19, 0), days, device)

    private fun week(
        start: LocalDate,
        completed: Int,
        success: Boolean?,
        state: String,
    ) = StreakWeekDto(start, 3, completed, success, state, "Asia/Seoul", now, now)

    private fun batch(
        week: StreakWeekDto,
        best: Int,
    ) = StreakWeekBatchDto(UUID.randomUUID(), listOf(week), best)
}
