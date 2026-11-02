package com.learnrun.wear.sensor

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ResultReceiver
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.IntentCompat
import com.learnrun.wear.R
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * PHONE_WATCH 측정 동안 워치 프로세스를 지키는 foreground service(013 T017).
 * Health Services 세션은 앱이 꺼져도 돌지만, 샘플을 phone에 보내는 송신기는 이 프로세스에서 돈다.
 * 시작·종료는 [com.learnrun.wear.connection.WearWatchRuntime]이 조율한다. PHONE_WATCH는 센서 시작 전에 서비스 승격을 확인하고,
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
        val receiver = intent?.let { IntentCompat.getParcelableExtra(it, EXTRA_READY, ResultReceiver::class.java) }
        try {
            val types = intent?.getIntExtra(EXTRA_TYPES, TYPE_HEALTH) ?: TYPE_HEALTH
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, types)
            receiver?.send(READY, null)
        } catch (error: Exception) {
            receiver?.send(FAILED, null)
            android.util.Log.e("WearExerciseService", "운동 서비스 승격 실패", error)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_STOP) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    companion object {
        private const val CHANNEL_ID = "learnrun_measuring"
        private const val NOTIFICATION_ID = 13
        private const val ACTION_STOP = "com.learnrun.wear.action.STOP_MEASURING"
        private const val EXTRA_READY = "ready"
        private const val EXTRA_TYPES = "foreground_types"
        const val TYPE_HEALTH = ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH
        const val TYPE_LOCATION = ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        private const val READY = 1
        private const val FAILED = 2

        // 서비스 승격 확인용 잠정 상한이다. 013의 전체 시작 확인 상한 10초 안에서 기다린다.
        private const val START_TIMEOUT_MS = 5_000L

        fun start(context: Context) {
            context.startForegroundService(Intent(context, WearExerciseService::class.java))
        }

        /** PHONE_WATCH는 서비스가 실제로 승격됐다는 응답까지 확인하고 성공을 알린다. 정리는 호출자가 소유한다. */
        suspend fun startAndAwait(
            context: Context,
            types: Int = TYPE_HEALTH,
        ) {
            val ready =
                withTimeoutOrNull(START_TIMEOUT_MS) {
                    suspendCancellableCoroutine<Unit> { continuation ->
                        val receiver =
                            object : ResultReceiver(Handler(Looper.getMainLooper())) {
                                override fun onReceiveResult(
                                    resultCode: Int,
                                    resultData: Bundle?,
                                ) {
                                    if (!continuation.isActive) return
                                    if (resultCode == READY) {
                                        continuation.resume(Unit)
                                    } else {
                                        continuation.resumeWithException(IllegalStateException("운동 서비스 승격 실패"))
                                    }
                                }
                            }
                        context.startForegroundService(
                            Intent(context, WearExerciseService::class.java).putExtra(EXTRA_READY, receiver).putExtra(EXTRA_TYPES, types),
                        )
                    }
                    true
                }
            check(ready == true) { "운동 서비스 승격 확인 시간 초과" }
        }

        /** 시작 직후여도 안전하게 내리도록 서비스가 startForeground를 부른 뒤 스스로 멈추게 한다. */
        fun stop(context: Context) {
            val intent = Intent(context, WearExerciseService::class.java)
            try {
                context.startForegroundService(intent.setAction(ACTION_STOP))
            } catch (_: IllegalStateException) {
                // 백그라운드라 시작 요청이 막히면 이미 떠 있는 서비스를 바로 내린다.
                context.stopService(intent)
            }
        }
    }
}
