package com.learnrun.wear.sensor

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ResultReceiver
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.learnrun.wear.R
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger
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
        if (intent?.getBooleanExtra(EXTRA_COUNTED, false) == true) pendingStarts.decrementAndGet()
        val hasLocation = hasAny(LOCATION_PERMISSIONS)
        val hasHealth = hasAny(HEALTH_PERMISSIONS)
        val outcome =
            promote(
                requested = intent?.getIntExtra(EXTRA_TYPES, TYPE_HEALTH) ?: TYPE_HEALTH,
                stopRequested = intent?.action == ACTION_STOP,
                hasLocation = hasAny(LOCATION_PERMISSIONS),
                hasHealth = hasAny(HEALTH_PERMISSIONS),
                accepts = { types -> tryStartForeground(notification, types) },
            )
        if (outcome.ready) {
            // 실제로 승격된 종류를 알린다. 일부만 승격됐으면 호출 쪽이 빠진 종류를 다음에 다시 요청한다.
            receiver?.send(READY, Bundle().apply { putInt(EXTRA_PROMOTED, outcome.promoted) })
        } else {
            android.util.Log.w("WearExerciseService", "운동 서비스 승격 실패 fallback=${outcome.fallback}")
            receiver?.send(FAILED, null)
        }
        running = outcome.running
        if (outcome.stopForeground) ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        if (outcome.stopSelf) stopSelf(startId)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        sensorCleanups.toList().forEach { cleanup ->
            try {
                cleanup()
            } catch (error: Exception) {
                android.util.Log.w("WearExerciseService", "직접 센서 해제 실패", error)
            }
        }
        super.onDestroy()
    }

    // 권한이 빠진 종류면 startForeground가 예외를 던진다.
    private fun tryStartForeground(
        notification: android.app.Notification,
        types: Int,
    ): Boolean =
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, types)
            true
        } catch (error: Exception) {
            android.util.Log.w("WearExerciseService", "운동 서비스 종류 거절 types=$types: ${error.javaClass.simpleName}")
            false
        }

    /** [promote]의 결정. 기기 없이 테스트한다. */
    internal data class Promotion(
        val promoted: Int,
        val fallback: Int,
        val ready: Boolean,
        val running: Boolean,
        val stopForeground: Boolean,
        val stopSelf: Boolean,
    )

    companion object {
        // 서비스가 예기치 않게 내려가도 센서와 CPU 유지 잠금을 남기지 않는다.
        internal val sensorCleanups = java.util.concurrent.CopyOnWriteArraySet<() -> Unit>()

        /**
         * 시작 요청 하나를 어떻게 처리할지 정한다. [accepts]는 그 종류로 startForeground를 불러 성공했는지 돌려준다.
         * - 권한 있는 요청 종류를 큰 묶음부터 시도해 승격되면 READY다. 중지 요청이면 승격한 뒤 바로 내린다.
         * - 요청 종류가 모두 거절되면(예: 백그라운드의 위치 종류) startForeground 계약을 지키려고 권한 있는 다른 종류로
         *   한 번 승격한 뒤 내리고 FAILED를 알린다.
         * - 그 대체 승격까지 거절되면 계약을 지킬 수 없다. 호출 쪽이 권한 있는 종류만 요청하고([startAndAwait]·[stop]),
         *   GPS 준비는 화면이 보일 때만 위치 종류를 요청해서 이 경우가 생기지 않게 막는다. 여기서는 방어로 내리기만 한다.
         */
        internal fun promote(
            requested: Int,
            stopRequested: Boolean,
            hasLocation: Boolean,
            hasHealth: Boolean,
            accepts: (Int) -> Boolean,
        ): Promotion {
            val granted = grantedTypes(requested, hasLocation, hasHealth)
            val promoted = candidateTypes(granted).firstOrNull(accepts) ?: 0
            if (promoted != 0) {
                return Promotion(
                    promoted,
                    0,
                    ready = true,
                    running = !stopRequested,
                    stopForeground = stopRequested,
                    stopSelf = stopRequested,
                )
            }
            val fallback = lastResortTypes(granted, hasLocation, hasHealth).firstOrNull(accepts) ?: 0
            return Promotion(0, fallback, ready = false, running = false, stopForeground = fallback != 0, stopSelf = true)
        }

        /** 중지할 때 시작 요청(STOP)을 보낼지, 바로 내릴지. 시작 요청을 보내면 서비스가 startForeground를 불러야 한다. */
        internal fun stopWithStartRequest(
            types: Int,
            hasLocation: Boolean,
            hasHealth: Boolean,
            running: Boolean,
            pendingStarts: Int,
        ): Boolean {
            val startable = grantedTypes(types, hasLocation, hasHealth) != 0 || lastResortTypes(types, hasLocation, hasHealth).isNotEmpty()
            return startable && (running || pendingStarts > 0)
        }

        private const val CHANNEL_ID = "learnrun_measuring"
        private const val NOTIFICATION_ID = 13
        private const val ACTION_STOP = "com.learnrun.wear.action.STOP_MEASURING"
        private const val EXTRA_READY = "ready"
        private const val EXTRA_TYPES = "foreground_types"
        const val TYPE_HEALTH = ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH
        const val TYPE_LOCATION = ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        private const val READY = 1
        private const val FAILED = 2
        private const val EXTRA_PROMOTED = "promoted_types"

        // 승격된 채 떠 있는지. 떠 있지 않으면 중지에 시작 요청을 보내지 않는다(startForeground 계약을 만들지 않는다).
        @Volatile
        private var running = false

        // 보냈지만 아직 onStartCommand가 처리하지 않은 시작 요청 수.
        private val pendingStarts = AtomicInteger(0)
        private const val EXTRA_COUNTED = "counted_start"

        // 서비스 승격 확인용 잠정 상한이다. 013의 전체 시작 확인 상한 10초 안에서 기다린다.
        private const val START_TIMEOUT_MS = 5_000L

        fun start(context: Context) {
            context.startForegroundService(Intent(context, WearExerciseService::class.java))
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
        internal fun candidateTypes(types: Int): List<Int> =
            if (types == 0) emptyList() else listOf(types) + ALL_TYPES.filter { types and it != 0 && it != types }

        /** 요청한 종류가 모두 거절됐을 때 계약만 지키려고 시도할, 요청에 없던 권한 있는 종류. */
        internal fun lastResortTypes(
            requested: Int,
            hasLocation: Boolean,
            hasHealth: Boolean,
        ): List<Int> = ALL_TYPES.filter { requested and it == 0 && grantedTypes(it, hasLocation, hasHealth) != 0 }

        private val ALL_TYPES = listOf(TYPE_HEALTH, TYPE_LOCATION)
        private val LOCATION_PERMISSIONS = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

        // FOREGROUND_SERVICE_TYPE_HEALTH가 요구하는 권한 중 이 앱이 선언한 것(API 36부터 BODY_SENSORS 대신 READ_HEART_RATE).
        private val HEALTH_PERMISSIONS =
            listOf(Manifest.permission.ACTIVITY_RECOGNITION, Manifest.permission.BODY_SENSORS, "android.permission.health.READ_HEART_RATE")

        private fun Context.hasAny(permissions: List<String>): Boolean =
            permissions.any { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }

        /**
         * PHONE_WATCH는 서비스가 실제로 승격됐다는 응답까지 확인하고 성공을 알린다. 정리는 호출자가 소유한다.
         * 실제로 승격된 종류를 돌려준다. 권한이 없는 종류는 빼고 요청한다.
         */
        suspend fun startAndAwait(
            context: Context,
            requested: Int = TYPE_HEALTH,
        ): Int {
            // 남는 종류가 없으면 서비스를 띄우지 않고 실패로 알린다.
            val types = grantedTypes(requested, context.hasAny(LOCATION_PERMISSIONS), context.hasAny(HEALTH_PERMISSIONS))
            check(types != 0) { "운동 서비스 종류에 필요한 권한 없음 requested=$requested" }
            val promoted =
                withTimeoutOrNull(START_TIMEOUT_MS) {
                    suspendCancellableCoroutine<Int> { continuation ->
                        val receiver =
                            object : ResultReceiver(Handler(Looper.getMainLooper())) {
                                override fun onReceiveResult(
                                    resultCode: Int,
                                    resultData: Bundle?,
                                ) {
                                    if (!continuation.isActive) return
                                    if (resultCode == READY) {
                                        continuation.resume(resultData?.getInt(EXTRA_PROMOTED, types) ?: types)
                                    } else {
                                        continuation.resumeWithException(IllegalStateException("운동 서비스 승격 실패"))
                                    }
                                }
                            }
                        pendingStarts.incrementAndGet()
                        try {
                            context.startForegroundService(
                                Intent(context, WearExerciseService::class.java)
                                    .putExtra(EXTRA_READY, receiver)
                                    .putExtra(EXTRA_TYPES, types)
                                    .putExtra(EXTRA_COUNTED, true),
                            )
                        } catch (error: Exception) {
                            pendingStarts.decrementAndGet()
                            throw error
                        }
                    }
                }
            return checkNotNull(promoted) { "운동 서비스 승격 확인 시간 초과" }
        }

        /**
         * 시작 직후여도 안전하게 내리도록 서비스가 startForeground를 부른 뒤 스스로 멈추게 한다.
         * [types]는 마지막으로 띄운 종류다. 심박 권한이 없는데 심박 종류로 승격하다 거절되지 않게 기본값을 쓰지 않는다.
         * 서비스가 떠 있지도, 시작 요청이 처리 중이지도 않거나 승격할 수 있는 종류가 없으면 시작 요청 대신 바로 내린다.
         * 시작 요청을 보내면 startForeground를 불러야 하는데, 그럴 수 없으면 OS가 프로세스를 죽이기 때문이다.
         */
        fun stop(
            context: Context,
            types: Int,
        ) {
            val intent = Intent(context, WearExerciseService::class.java).putExtra(EXTRA_TYPES, types)
            val withStart =
                stopWithStartRequest(
                    types,
                    context.hasAny(LOCATION_PERMISSIONS),
                    context.hasAny(HEALTH_PERMISSIONS),
                    running,
                    pendingStarts.get(),
                )
            if (!withStart) {
                context.stopService(intent)
                return
            }
            try {
                context.startForegroundService(intent.setAction(ACTION_STOP))
            } catch (_: IllegalStateException) {
                // 백그라운드라 시작 요청이 막히면 이미 떠 있는 서비스를 바로 내린다.
                context.stopService(intent)
            }
        }
    }
}
