package com.learnrun.core.data.friends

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
 * 014 친구 알림 표시(T050, contracts/fcm-messages.md "앱 수신 처리" 5). 채널 `friends`("친구 소식", 기본 중요도)에 띄우고,
 * 알림 id는 type·collapse key로 정해 같은 친구의 알림을 덮어쓴다. 탭하면 런처 intent에 [EXTRA_DESTINATION]=[DESTINATION_FRIENDS]를
 * 실어 app의 MainActivity가 친구 탭을 연다. 친구 기록·상세로 가는 경로는 없다(spec FR-016).
 */
@Singleton
class FriendNotificationPublisher
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        private val manager = NotificationManagerCompat.from(context)

        /** 앱 알림이나 `friends` 채널이 꺼져 있으면 false. 설정 화면 안내(spec FR-022)도 이 값을 쓴다. */
        val enabled: Boolean
            get() =
                manager.areNotificationsEnabled() &&
                    manager.getNotificationChannel(CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE

        fun ensureChannel() {
            val channel =
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.friends_channel_name),
                    NotificationManager.IMPORTANCE_DEFAULT,
                )
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }

        @Suppress("MissingPermission")
        fun show(
            type: String,
            collapseKey: String,
            text: String,
        ) {
            ensureChannel()
            val notification =
                NotificationCompat
                    .Builder(context, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_friend_notification)
                    .setContentText(text)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                    .setContentIntent(openFriends())
                    .setAutoCancel(true)
                    .setCategory(NotificationCompat.CATEGORY_SOCIAL)
                    .build()
            if (manager.areNotificationsEnabled()) manager.notify(notificationId(type, collapseKey), notification)
        }

        private fun openFriends(): PendingIntent {
            val intent =
                (context.packageManager.getLaunchIntentForPackage(context.packageName) ?: Intent())
                    .setPackage(context.packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra(EXTRA_DESTINATION, DESTINATION_FRIENDS)
            return PendingIntent.getActivity(
                context,
                REQUEST_OPEN,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        companion object {
            const val CHANNEL_ID = "friends"
            const val EXTRA_DESTINATION = "destination"
            const val DESTINATION_FRIENDS = "friends"
            private const val REQUEST_OPEN = 14_001

            fun notificationId(
                type: String,
                collapseKey: String,
            ): Int = "$type/$collapseKey".hashCode()
        }
    }
