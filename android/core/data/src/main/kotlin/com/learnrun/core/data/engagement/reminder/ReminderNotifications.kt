package com.learnrun.core.data.engagement.reminder

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.learnrun.core.data.R
import com.learnrun.core.data.push.ensureHighImportanceChannel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 012 하루 한 번 달리기 알림(research R8·R10, T054). 채널 `run_reminder_v2`("러닝 알림", 높은 중요도라 상단 팝업으로 뜬다)에 한 건만 띄운다.
 * 제목은 앱 이름, 본문은 그날의 달리기 문구다. 제목만 두면 삼성 알림창에서 펼쳤을 때 아래가 비어 글자가 위로 몰린다.
 * 돌아보기는 펼쳤을 때만 문구 다음 줄에 붙인다. 알림 어디를 눌러도 앱을 열어 005 달리기 시작 화면으로 간다(FR-018). action button은 두지 않는다.
 * core:data는 화면을 모르므로 런처 intent에 [EXTRA_OPEN_PRERUN]을 실어 app의 MainActivity가 받는다(006 RunNotification 방식).
 */
@Singleton
class ReminderNotifications
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        private val manager = NotificationManagerCompat.from(context)

        /** 채널이 꺼져 있거나 앱 알림이 꺼져 있으면 false. 예전 채널을 꺼 둔 사용자는 새 채널도 꺼진 채로 넘어온다. */
        val enabled: Boolean
            get() {
                ensureChannel()
                return manager.areNotificationsEnabled() &&
                    manager.getNotificationChannel(CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE
            }

        fun ensureChannel() {
            context.getSystemService(NotificationManager::class.java).ensureHighImportanceChannel(
                id = CHANNEL_ID,
                name = context.getString(R.string.engagement_reminder_channel_name),
                legacyId = LEGACY_CHANNEL_ID,
            )
        }

        @Suppress("MissingPermission")
        fun show(
            message: String,
            lookback: String?,
        ) {
            ensureChannel()
            val notification =
                NotificationCompat
                    .Builder(context, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_engagement_reminder)
                    .setContentTitle(context.applicationInfo.loadLabel(context.packageManager))
                    .setContentText(message)
                    .apply { lookback?.let { setStyle(NotificationCompat.BigTextStyle().bigText("$message\n$it")) } }
                    .setContentIntent(openPreRun())
                    .setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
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
            // S15P31E104-630: 기본 중요도라 상단 팝업이 안 떠 HIGH로 새로 만든 채널. 예전 `run_reminder`는 지운다.
            const val CHANNEL_ID = "run_reminder_v2"
            const val LEGACY_CHANNEL_ID = "run_reminder"
            const val EXTRA_OPEN_PRERUN = "com.learnrun.engagement.OPEN_PRERUN"
            const val NOTIFICATION_ID = 12_001
            private const val REQUEST_OPEN = 12_002
        }
    }
