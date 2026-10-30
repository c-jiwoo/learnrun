package com.learnrun.wear.sensor

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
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
        val requested = intent?.getIntExtra(EXTRA_TYPES, TYPE_HEALTH) ?: TYPE_HEALTH
        val started = startForegroundWith(notification, candidateTypes(requested))
        // 요청한 종류가 모두 거절됐으면(예: 백그라운드에서 위치 종류) startForeground 계약을 지키려고 권한이 있는 다른 종류로
        // 한 번 띄운 뒤 바로 내린다. 계약을 어기면 OS가 프로세스를 죽인다(ForegroundServiceDidNotStartInTimeException).
        // 권한 있는 종류가 하나도 없으면 계약을 지킬 수 없지만, 호출 쪽([start])이 권한 있는 종류만 넘기므로 생기지 않는다.
        val fallback =
            if (started) {
                false
            } else {
                val others = lastResortTypes(requested, hasLocation = hasAny(LOCATION_PERMISSIONS), hasHealth = hasAny(HEALTH_PERMISSIONS))
                startForegroundWith(notification, others).also {
                    Log.w(TAG, "요청한 foreground service 종류를 모두 거절당해 내림 types=$requested fallback=$it")
                }
            }
        if (!started || intent?.action == ACTION_STOP) {
            if (started || fallback) ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    // 권한이 빠진 종류가 섞이면 startForeground가 예외를 던진다. 후보를 차례로 시도한다.
    private fun startForegroundWith(
        notification: android.app.Notification,
        candidates: List<Int>,
    ): Boolean {
        for (candidate in candidates) {
            try {
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, candidate)
                return true
            } catch (e: RuntimeException) {
                Log.w(TAG, "foreground service 종류 거절 types=$candidate: ${e.javaClass.simpleName}")
            }
        }
        return false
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

        /**
         * [types]는 [TYPE_HEALTH]·[TYPE_LOCATION]을 합친 값이다. 이미 떠 있으면 종류만 바꾼다.
         * 권한이 없는 종류는 빼고 띄운다. 남는 종류가 없으면 띄우지 않고 0을 돌려준다. 띄운 종류를 돌려준다.
         */
        fun start(
            context: Context,
            types: Int = TYPE_HEALTH,
        ): Int {
            val granted =
                grantedTypes(types, hasLocation = context.hasAny(LOCATION_PERMISSIONS), hasHealth = context.hasAny(HEALTH_PERMISSIONS))
            if (granted == 0) return 0
            context.startForegroundService(Intent(context, WearExerciseService::class.java).putExtra(EXTRA_TYPES, granted))
            return granted
        }

        /** 권한이 있는 종류만 남긴다. 위치 종류는 위치 권한, 심박 종류는 운동·심박 권한이 하나라도 있어야 띄울 수 있다. */
        internal fun grantedTypes(
            types: Int,
            hasLocation: Boolean,
            hasHealth: Boolean,
        ): Int {
            var granted = types
            if (!hasLocation) granted = granted and TYPE_LOCATION.inv()
            if (!hasHealth) granted = granted and TYPE_HEALTH.inv()
            return granted
        }

        /** 요청한 종류를 먼저 쓰고, 거절되면 그 안의 한 종류씩 시도한다. */
        internal fun candidateTypes(types: Int): List<Int> = listOf(types) + ALL_TYPES.filter { types and it != 0 && it != types }

        /** 요청한 종류가 모두 거절됐을 때 계약만 지키려고 시도할, 요청에 없던 권한 있는 종류. */
        internal fun lastResortTypes(
            requested: Int,
            hasLocation: Boolean,
            hasHealth: Boolean,
        ): List<Int> = ALL_TYPES.filter { requested and it == 0 && grantedTypes(it, hasLocation, hasHealth) != 0 }

        private val LOCATION_PERMISSIONS = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

        // FOREGROUND_SERVICE_TYPE_HEALTH가 요구하는 권한 중 이 앱이 선언한 것(API 36부터 BODY_SENSORS 대신 READ_HEART_RATE).
        private val HEALTH_PERMISSIONS =
            listOf(Manifest.permission.ACTIVITY_RECOGNITION, Manifest.permission.BODY_SENSORS, "android.permission.health.READ_HEART_RATE")

        private fun Context.hasAny(permissions: List<String>): Boolean =
            permissions.any { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }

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
