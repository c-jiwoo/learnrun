package com.learnrun.feature.tracking.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.learnrun.core.domain.tracking.RunSessionSnapshot
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.feature.tracking.R
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject

/**
 * 진행 중 알림(research 1절, FR-001, T042). `IMPORTANCE_LOW` 채널 "달리기 기록"에 경과 시간(시스템 chronometer)과 거리를 보여 준다.
 * 일시정지·재개는 알림에서 바로 처리한다. "종료"는 실수를 막으려고 달리기 화면을 열고 길게 누르기로 끝내게 한다(FR-003).
 */
class RunNotification
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        private val manager = NotificationManagerCompat.from(context)

        /** 알림 권한이 없으면 서비스는 그대로 돌고 알림만 숨는다. 화면이 시작 때 한 번 알린다. */
        val enabled: Boolean get() = manager.areNotificationsEnabled()

        fun ensureChannel() {
            val channel =
                NotificationChannel(CHANNEL_ID, context.getString(R.string.tracking_channel_name), NotificationManager.IMPORTANCE_LOW)
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }

        fun build(snapshot: RunSessionSnapshot?): Notification {
            val paused = snapshot?.state == RunSessionState.PAUSED
            val elapsed = snapshot?.elapsedMs ?: 0
            val builder =
                NotificationCompat
                    .Builder(context, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_tracking_activity)
                    .setContentTitle(
                        context.getString(
                            if (paused) R.string.tracking_notification_paused_title else R.string.tracking_notification_title,
                        ),
                    ).setContentText(context.getString(R.string.tracking_notification_distance, km(snapshot?.distanceMeters ?: 0.0)))
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setCategory(NotificationCompat.CATEGORY_WORKOUT)
                    .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                    .setContentIntent(openRunScreen())
                    // 경과 시간은 시스템이 그린다. 일시정지 중에는 멈춰 둔다.
                    .setUsesChronometer(!paused)
                    .setWhen(System.currentTimeMillis() - elapsed)
            if (paused) {
                builder.addAction(0, context.getString(R.string.tracking_action_resume), serviceAction(RunTrackingService.ACTION_RESUME))
            } else {
                builder.addAction(0, context.getString(R.string.tracking_action_pause), serviceAction(RunTrackingService.ACTION_PAUSE))
            }
            builder.addAction(0, context.getString(R.string.tracking_action_finish), openRunScreen())
            return builder.build()
        }

        /** 일시정지 30분 알림(FR-032). 한 번만 띄운다. */
        fun pauseLong(): Notification =
            NotificationCompat
                .Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_tracking_activity)
                .setContentTitle(context.getString(R.string.tracking_pause_long_title))
                .setContentText(context.getString(R.string.tracking_pause_long_text))
                .setContentIntent(openRunScreen())
                .setAutoCancel(true)
                .addAction(0, context.getString(R.string.tracking_action_resume), serviceAction(RunTrackingService.ACTION_RESUME))
                .build()

        @Suppress("MissingPermission")
        fun notify(
            id: Int,
            notification: Notification,
        ) {
            // 권한이 없으면 조용히 건너뛴다(시작 때 화면에서 한 번 알림).
            if (enabled) manager.notify(id, notification)
        }

        fun cancel(id: Int) {
            manager.cancel(id)
        }

        private fun serviceAction(action: String): PendingIntent =
            PendingIntent.getService(
                context,
                action.hashCode(),
                Intent(context, RunTrackingService::class.java).setAction(action),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

        // 앱을 열어 달리기 화면으로 간다. app 모듈 MainActivity가 [EXTRA_OPEN_RUN]을 보고 달리기 화면으로 보낸다.
        private fun openRunScreen(): PendingIntent {
            val launch =
                appLauncher()
                    .putExtra(EXTRA_OPEN_RUN, true)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            return PendingIntent.getActivity(
                context,
                OPEN_REQUEST,
                launch,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }

        // debug 빌드는 샘플·시뮬레이터 화면을 taskAffinity가 다른 launcher로 더 둔다. getLaunchIntentForPackage는 그중 먼저 선언된
        // 것을 돌려주므로 앱 기본 task의 launcher(MainActivity)를 직접 고른다.
        private fun appLauncher(): Intent {
            val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(context.packageName)
            val activity =
                context.packageManager
                    .queryIntentActivities(main, 0)
                    .map { it.activityInfo }
                    .firstOrNull { it.taskAffinity == context.applicationInfo.taskAffinity }
                    ?: return context.packageManager.getLaunchIntentForPackage(context.packageName) ?: Intent()
            return main.setClassName(activity.packageName, activity.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        private fun km(meters: Double): String = String.format(Locale.US, "%.2f", meters / 1_000)

        companion object {
            const val CHANNEL_ID = "run_tracking"
            const val NOTIFICATION_ID = 6_001
            const val PAUSE_LONG_ID = 6_002
            const val EXTRA_OPEN_RUN = "com.learnrun.extra.OPEN_RUN"
            private const val OPEN_REQUEST = 6_000
        }
    }
