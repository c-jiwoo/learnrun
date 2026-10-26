package com.learnrun.core.data.engagement.reminder

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.learnrun.core.data.R
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 012 하루 한 번 달리기 알림(research R8·R10, T054). 채널 `run_reminder`("달리기 알림", 기본 중요도)에 한 건만 띄운다.
 * 알림 어디를 눌러도 앱을 열어 005 달리기 시작 화면으로 간다(FR-018). 돌아보기는 본문에만 넣고 action button은 두지 않는다.
 * core:data는 화면을 모르므로 런처 intent에 [EXTRA_OPEN_PRERUN]을 실어 app의 MainActivity가 받는다(006 RunNotification 방식).
 */
@Singleton
class ReminderNotifications
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        private val manager = NotificationManagerCompat.from(context)

        /** 채널이 꺼져 있거나 앱 알림이 꺼져 있으면 false. */
        val enabled: Boolean
            get() =
                manager.areNotificationsEnabled() &&
                    manager.getNotificationChannel(CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE

        fun ensureChannel() {
            val channel =
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.engagement_reminder_channel_name),
                    NotificationManager.IMPORTANCE_DEFAULT,
                )
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }

        @Suppress("MissingPermission")
        fun show(
            title: String,
            body: String?,
        ) {
            ensureChannel()
            val notification =
                NotificationCompat
                    .Builder(context, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_engagement_reminder)
                    .setContentTitle(title)
                    .apply { body?.let { setContentText(it) } }
                    .setContentIntent(openPreRun())
                    .setAutoCancel(true)
                    .setCategory(NotificationCompat.CATEGORY_REMINDER)
                    .build()
            if (manager.areNotificationsEnabled()) manager.notify(NOTIFICATION_ID, notification)
        }

        fun cancelShown() = manager.cancel(NOTIFICATION_ID)

        private fun openPreRun(): PendingIntent {
            val intent =
                (context.packageManager.getLaunchIntentForPackage(context.packageName) ?: Intent())
                    .setPackage(context.packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra(EXTRA_OPEN_PRERUN, true)
            return PendingIntent.getActivity(
                context,
                REQUEST_OPEN,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        companion object {
            const val CHANNEL_ID = "run_reminder"
            const val EXTRA_OPEN_PRERUN = "com.learnrun.engagement.OPEN_PRERUN"
            const val NOTIFICATION_ID = 12_001
            private const val REQUEST_OPEN = 12_002
        }
    }
