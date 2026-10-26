package com.learnrun.app.watch

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.learnrun.app.MainActivity
import com.learnrun.app.R
import com.learnrun.core.domain.model.RunId

/** 워치 기록 결과 알림(013 FR-026). 알림 권한이 없으면 띄우지 않고 다음 앱 실행 때 결과 화면으로 보내는 경로에 맡긴다. */
class WatchResultNotifier(
    context: Context,
) {
    private val appContext = context.applicationContext

    fun notify(runId: RunId) {
        val manager = appContext.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, appContext.getString(R.string.watch_result_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )
        if (!NotificationManagerCompat.from(appContext).areNotificationsEnabled()) return
        val open =
            PendingIntent.getActivity(
                appContext,
                runId.hashCode(),
                Intent(appContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val notification =
            NotificationCompat
                .Builder(appContext, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(appContext.getString(R.string.watch_result_title))
                .setContentText(appContext.getString(R.string.watch_result_body))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
        try {
            manager.notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            Unit
        }
    }

    private companion object {
        const val CHANNEL_ID = "learnrun_watch_result"
        const val NOTIFICATION_ID = 1306
    }
}
