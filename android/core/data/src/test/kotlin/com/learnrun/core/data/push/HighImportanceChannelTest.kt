package com.learnrun.core.data.push

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.engagement.reminder.ReminderNotifications
import com.learnrun.core.data.weeklyreport.WeeklyReportNotificationPublisher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate

// S15P31E104-630: 주간 리포트·러닝 알림 채널을 IMPORTANCE_HIGH 새 id로 만들고 예전 기본 중요도 채널을 지운다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HighImportanceChannelTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(NotificationManager::class.java)

    @Test
    fun `주간 리포트 채널은 HIGH 새 채널로 만들고 예전 채널을 지운다`() {
        legacy(WeeklyReportNotificationPublisher.LEGACY_CHANNEL_ID, NotificationManager.IMPORTANCE_DEFAULT)

        WeeklyReportNotificationPublisher(context).ensureChannel()

        val channel = manager.getNotificationChannel(WeeklyReportNotificationPublisher.CHANNEL_ID)
        assertEquals("weekly_report_v2", channel.id)
        assertEquals("주간 리포트", channel.name)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
        assertNull(manager.getNotificationChannel(WeeklyReportNotificationPublisher.LEGACY_CHANNEL_ID))
    }

    @Test
    fun `러닝 알림 채널은 HIGH 새 채널로 만들고 예전 채널을 지우며 알림도 PRIORITY_HIGH다`() {
        legacy(ReminderNotifications.LEGACY_CHANNEL_ID, NotificationManager.IMPORTANCE_DEFAULT)
        val notifications = ReminderNotifications(context)

        notifications.show("오늘은 기록 유지 러닝 날이에요", null)

        val channel = manager.getNotificationChannel(ReminderNotifications.CHANNEL_ID)
        assertEquals("run_reminder_v2", channel.id)
        assertEquals("러닝 알림", channel.name)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
        assertNull(manager.getNotificationChannel(ReminderNotifications.LEGACY_CHANNEL_ID))
        val shown = shadowOf(manager).allNotifications.single()
        assertEquals(ReminderNotifications.CHANNEL_ID, shown.channelId)
        @Suppress("DEPRECATION")
        assertEquals(NotificationCompat.PRIORITY_HIGH, shown.priority)
        assertEquals(NotificationCompat.CATEGORY_REMINDER, shown.category)
    }

    @Test
    fun `예전 채널을 꺼 둔 사용자는 새 채널도 꺼진 채라 enabled가 false다`() {
        legacy(WeeklyReportNotificationPublisher.LEGACY_CHANNEL_ID, NotificationManager.IMPORTANCE_NONE)
        legacy(ReminderNotifications.LEGACY_CHANNEL_ID, NotificationManager.IMPORTANCE_NONE)

        assertFalse(WeeklyReportNotificationPublisher(context).enabled)
        assertFalse(ReminderNotifications(context).enabled)
        assertNull(manager.getNotificationChannel(WeeklyReportNotificationPublisher.LEGACY_CHANNEL_ID))
        assertNull(manager.getNotificationChannel(ReminderNotifications.LEGACY_CHANNEL_ID))
    }

    @Test
    fun `예전 채널을 조용히(LOW)로 낮춘 사용자는 새 채널도 LOW라 상단 팝업으로 올리지 않는다`() {
        legacy(WeeklyReportNotificationPublisher.LEGACY_CHANNEL_ID, NotificationManager.IMPORTANCE_LOW)

        WeeklyReportNotificationPublisher(context).ensureChannel()

        assertEquals(
            NotificationManager.IMPORTANCE_LOW,
            manager.getNotificationChannel(WeeklyReportNotificationPublisher.CHANNEL_ID).importance,
        )
        assertNull(manager.getNotificationChannel(WeeklyReportNotificationPublisher.LEGACY_CHANNEL_ID))
    }

    @Test
    fun `예전 채널이 없는 새 설치도 HIGH 채널로 켜져 있고 알림은 새 채널에 뜬다`() {
        val publisher = WeeklyReportNotificationPublisher(context)

        assertTrue(publisher.enabled)
        publisher.show(LocalDate.parse("2026-11-09"))

        assertEquals(
            NotificationManager.IMPORTANCE_HIGH,
            manager.getNotificationChannel(WeeklyReportNotificationPublisher.CHANNEL_ID).importance,
        )
        assertEquals(WeeklyReportNotificationPublisher.CHANNEL_ID, shadowOf(manager).allNotifications.single().channelId)
    }

    private fun legacy(
        id: String,
        importance: Int,
    ) = manager.createNotificationChannel(NotificationChannel(id, "예전", importance))
}
