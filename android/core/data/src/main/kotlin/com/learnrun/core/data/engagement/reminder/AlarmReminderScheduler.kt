package com.learnrun.core.data.engagement.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.engagement.room.ReminderScheduleEntity
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.engagement.ReminderPlanInput
import com.learnrun.core.domain.engagement.ReminderPlanner
import com.learnrun.core.domain.engagement.ReminderScheduler
import com.learnrun.core.domain.engagement.RescheduleReason
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 이 기기의 하루 한 번 알림 예약(research R7·R9, T055). 계정마다 PendingIntent 하나만 두고 다시 예약할 때마다 바꿔 끼운다.
 * 정확한 알람이 허용되면 `setExactAndAllowWhileIdle`, 아니면 `setAndAllowWhileIdle`(부정확)로 건다.
 * 꺼짐·요일 없음·알림 기기 아님·권한 없음·스테이지 없음이면 예약하지 않고 그 사유를 `reminder_schedule`에 남긴다.
 */
@Singleton
class AlarmReminderScheduler
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val databases: UserDatabaseProvider,
        private val environment: ReminderEnvironment,
        private val clock: Clock,
    ) : ReminderScheduler {
        private val alarms = context.getSystemService(AlarmManager::class.java)

        override suspend fun reschedule(reason: RescheduleReason) {
            val opened = databases.current.value
            val settings = environment.settings()
            if (opened == null || settings == null) {
                cancelAlarm()
                return
            }
            val (completed, frequency) = environment.weekProgress()
            val zone = clock.zoneId()
            val plan =
                ReminderPlanner.next(
                    ReminderPlanInput(
                        enabled = settings.enabled,
                        time = settings.time,
                        days = settings.days,
                        isNotificationDevice = settings.notificationDeviceId == environment.deviceId(),
                        permissionGranted = environment.notificationsAllowed(),
                        hasStage = environment.hasStage(),
                        weekCompleted = completed,
                        weekFrequency = frequency,
                        now = clock.now(),
                        zone = zone,
                    ),
                )
            val fireAt = plan.fireAt?.toInstant()
            val exact = canScheduleExact()
            cancelAlarm()
            if (fireAt != null) {
                val operation = alarmIntent(fireAt.toEpochMilli())
                if (exact) {
                    alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fireAt.toEpochMilli(), operation)
                } else {
                    alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fireAt.toEpochMilli(), operation)
                }
            }
            opened.database.reminderDao().upsertSchedule(
                ReminderScheduleEntity(
                    userId = opened.userId.toString(),
                    scheduledFor = fireAt,
                    zoneId = zone,
                    exact = exact,
                    nextDisplayAt = fireAt,
                    blockedReason = plan.blockedReason,
                ),
            )
        }

        override suspend fun cancelAll() {
            cancelAlarm()
            val opened = databases.current.value ?: return
            opened.database.reminderDao().schedule(opened.userId.toString())?.let {
                opened.database.reminderDao().upsertSchedule(it.copy(scheduledFor = null, nextDisplayAt = null))
            }
        }

        fun canScheduleExact(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()

        private fun cancelAlarm() {
            PendingIntent
                .getBroadcast(context, REQUEST_ALARM, baseIntent(), FLAGS_NO_CREATE)
                ?.let {
                    alarms.cancel(it)
                    it.cancel()
                }
        }

        private fun alarmIntent(scheduledForMillis: Long): PendingIntent =
            PendingIntent.getBroadcast(
                context,
                REQUEST_ALARM,
                baseIntent().putExtra(ReminderAlarmReceiver.EXTRA_SCHEDULED_FOR, scheduledForMillis),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        // PendingIntent는 action·component로 같은지 본다. 예약과 취소가 같은 모양을 써야 하나만 남는다.
        private fun baseIntent(): Intent = Intent(context, ReminderAlarmReceiver::class.java).setAction(ReminderAlarmReceiver.ACTION_FIRE)

        companion object {
            const val REQUEST_ALARM = 12_010
            private const val FLAGS_NO_CREATE = PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        }
    }
