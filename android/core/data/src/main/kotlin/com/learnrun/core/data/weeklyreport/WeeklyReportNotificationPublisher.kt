package com.learnrun.core.data.weeklyreport

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.learnrun.core.data.R
import com.learnrun.core.data.push.ensureHighImportanceChannel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 018 주간 리포트 알림 표시(T074, contracts/android-interfaces.md "푸시"). 채널 `weekly_report_v2`("주간 리포트", 높은 중요도라 상단 팝업으로 뜬다)에
 * "지난주 리포트가 나왔어요"를 띄운다. 알림 id는 주마다 하나라 같은 주 알림은 덮어쓴다. 탭하면 런처 intent에
 * [EXTRA_DESTINATION]=[DESTINATION_WEEKLY_REPORT]와 [EXTRA_WEEK_START]를 실어 app의 MainActivity가 그 주 상세를 연다.
 */
@Singleton
class WeeklyReportNotificationPublisher
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        private val manager = NotificationManagerCompat.from(context)

        /** 앱 알림이나 [CHANNEL_ID] 채널이 꺼져 있으면 false. 예전 채널을 꺼 둔 사용자는 새 채널도 꺼진 채로 넘어온다. */
        val enabled: Boolean
            get() {
                ensureChannel()
                return manager.areNotificationsEnabled() &&
                    manager.getNotificationChannel(CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE
            }

        fun ensureChannel() {
            context.getSystemService(NotificationManager::class.java).ensureHighImportanceChannel(
                id = CHANNEL_ID,
                name = context.getString(R.string.weekly_report_channel_name),
                legacyId = LEGACY_CHANNEL_ID,
            )
        }

        @Suppress("MissingPermission")
        fun show(weekStart: LocalDate) {
            ensureChannel()
            val text = context.getString(R.string.weekly_report_ready_text)
            val notification =
                NotificationCompat
                    .Builder(context, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_weekly_report_notification)
                    .setContentText(text)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                    .setContentIntent(openReport(weekStart))
                    .setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
                    .build()
            if (manager.areNotificationsEnabled()) manager.notify(notificationId(weekStart), notification)
        }

        private fun openReport(weekStart: LocalDate): PendingIntent {
            val intent =
                (context.packageManager.getLaunchIntentForPackage(context.packageName) ?: Intent())
                    .setPackage(context.packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra(EXTRA_DESTINATION, DESTINATION_WEEKLY_REPORT)
                    .putExtra(EXTRA_WEEK_START, weekStart.toString())
            // 주마다 request code를 달리해 다른 주 알림의 extra를 덮어쓰지 않는다.
            return PendingIntent.getActivity(
                context,
                notificationId(weekStart),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        companion object {
            // S15P31E104-630: 기본 중요도라 상단 팝업이 안 떠 HIGH로 새로 만든 채널. 예전 `weekly_report`는 지운다.
            const val CHANNEL_ID = "weekly_report_v2"
            const val LEGACY_CHANNEL_ID = "weekly_report"

            const val EXTRA_DESTINATION = "destination"
            const val DESTINATION_WEEKLY_REPORT = "weekly_report"
            const val EXTRA_WEEK_START = "weekStart"

            fun notificationId(weekStart: LocalDate): Int = "weekly_report/$weekStart".hashCode()
        }
    }
