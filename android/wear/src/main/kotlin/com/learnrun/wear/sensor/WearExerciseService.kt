package com.learnrun.wear.sensor

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.learnrun.wear.R

/**
 * 측정과 GPS 준비 동안 워치 프로세스를 지키는 foreground service(013 T017).
 * Health Services 세션은 앱이 꺼져도 돌지만, 샘플을 phone에 보내는 송신기와 GPS 준비 상태 수집은 이 프로세스에서 돈다.
 * 시작·종료는 [com.learnrun.wear.connection.WearWatchRuntime]이 측정·GPS 준비에 맞춰 부른다. 필요한 종류가 바뀌면
 * 다시 시작 요청을 보내 종류를 바꾼다. 휴대폰+워치 측정은 심박(HEALTH), 워치만 달리기는 심박과 위치, GPS 준비는 위치다.
 * 중지도 시작 요청으로 보내 서비스가 startForeground를 부른 뒤 스스로 내려간다. 시작 직후 중지해도 제한 시간 예외가 나지 않는다.
 */
class WearExerciseService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.measuring_channel), NotificationManager.IMPORTANCE_LOW),
        )
        val notification =
            NotificationCompat
                .Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(getString(R.string.measuring_title))
                .setOngoing(true)
                .build()
        // 중지 요청이어도 먼저 startForeground를 불러야 시작 제한 시간 예외가 나지 않는다.
        startForegroundWith(notification, intent?.getIntExtra(EXTRA_TYPES, TYPE_HEALTH) ?: TYPE_HEALTH)
        if (intent?.action == ACTION_STOP) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    // 권한이 빠진 종류가 섞이면 startForeground가 예외를 던진다. 요청한 종류를 하나씩 줄여 가며 띄운다.
    private fun startForegroundWith(
        notification: android.app.Notification,
        types: Int,
    ) {
        val candidates = listOf(types) + ALL_TYPES.filter { types and it != 0 && it != types }
        for (candidate in candidates) {
            try {
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, candidate)
                return
            } catch (e: RuntimeException) {
                Log.w(TAG, "foreground service 종류 거절 types=$candidate: ${e.javaClass.simpleName}")
            }
        }
    }

    companion object {
        private const val TAG = "WearExerciseService"
        private const val CHANNEL_ID = "learnrun_measuring"
        private const val NOTIFICATION_ID = 13
        private const val ACTION_STOP = "com.learnrun.wear.action.STOP_MEASURING"
        private const val EXTRA_TYPES = "com.learnrun.wear.extra.FOREGROUND_TYPES"

        const val TYPE_HEALTH = ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH
        const val TYPE_LOCATION = ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        private val ALL_TYPES = listOf(TYPE_HEALTH, TYPE_LOCATION)

        /** [types]는 [TYPE_HEALTH]·[TYPE_LOCATION]을 합친 값이다. 이미 떠 있으면 종류만 바꾼다. */
        fun start(
            context: Context,
            types: Int = TYPE_HEALTH,
        ) {
            context.startForegroundService(Intent(context, WearExerciseService::class.java).putExtra(EXTRA_TYPES, types))
        }

        /** 시작 직후여도 안전하게 내리도록 서비스가 startForeground를 부른 뒤 스스로 멈추게 한다. */
        fun stop(
            context: Context,
            types: Int = TYPE_HEALTH,
        ) {
            val intent = Intent(context, WearExerciseService::class.java).putExtra(EXTRA_TYPES, types)
            try {
                context.startForegroundService(intent.setAction(ACTION_STOP))
            } catch (_: IllegalStateException) {
                // 백그라운드라 시작 요청이 막히면 이미 떠 있는 서비스를 바로 내린다.
                context.stopService(intent)
            }
        }
    }
}
