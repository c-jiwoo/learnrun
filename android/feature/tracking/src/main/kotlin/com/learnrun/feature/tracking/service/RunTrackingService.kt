package com.learnrun.feature.tracking.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.learnrun.feature.tracking.engine.ActiveRunSessionHolder
import com.learnrun.feature.tracking.engine.RunSessionControllerImpl
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 위치 foreground service(research 1절, T041). 화면이 꺼져도 프로세스를 살려 두고 1Hz 위치를 받게 한다.
 * 엔진은 [RunSessionControllerImpl]이 앱 범위 coroutine에서 돌리고, 이 서비스는 FGS·wake lock·진행 중 알림·배터리 수신을 맡는다.
 * 위치 콜백 전용 스레드는 `FusedLocationSource`가 구독마다 둔다.
 * 프로세스가 죽은 뒤 시스템이 다시 띄우지 않는다(START_NOT_STICKY). 앱을 다시 열 때 이어 간다(FR-005).
 */
@AndroidEntryPoint
class RunTrackingService : LifecycleService() {
    @Inject lateinit var controller: RunSessionControllerImpl

    @Inject lateinit var holder: ActiveRunSessionHolder

    @Inject lateinit var notification: RunNotification

    private var wakeLock: PowerManager.WakeLock? = null

    private val batteryReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) {
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                if (level < 0 || scale <= 0) return
                lifecycleScope.launch { controller.onBatteryLevel(level * 100 / scale) }
            }
        }

    override fun onCreate() {
        super.onCreate()
        notification.ensureChannel()
        if (!enterForeground()) {
            lifecycleScope.launch {
                controller.onForegroundFailed()
                stopSelf()
            }
            return
        }
        // 1Hz 위치 콜백 사이에도 구간 타이머·메트로놈·음성 큐가 밀리지 않게 잡는다(research 1절).
        wakeLock =
            getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)
                .apply { acquire(MAX_WAKE_MS) }
        ContextCompat.registerReceiver(
            this,
            batteryReceiver,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        lifecycleScope.launch {
            // 거리는 10초마다(중간 저장 주기) 갱신한다. 상태가 바뀌면 바로 갱신한다.
            holder.snapshot
                .map { it?.let { snapshot -> Triple(snapshot.state, snapshot.elapsedMs / NOTIFY_INTERVAL_MS, snapshot.runId) } to it }
                .distinctUntilChanged { old, new -> old.first == new.first }
                .collect { (key, snapshot) ->
                    if (key == null || snapshot == null) {
                        stopSelf()
                    } else {
                        notification.notify(RunNotification.NOTIFICATION_ID, notification.build(snapshot))
                    }
                }
        }
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_PAUSE -> lifecycleScope.launch { controller.pause() }
            ACTION_RESUME -> lifecycleScope.launch { controller.resume() }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(batteryReceiver) }
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
        super.onDestroy()
    }

    // Android 14+는 위치 타입을 밝혀야 하고, 앱이 보이지 않으면 시작이 거절된다.
    private fun enterForeground(): Boolean =
        try {
            ServiceCompat.startForeground(
                this,
                RunNotification.NOTIFICATION_ID,
                notification.build(holder.snapshot.value),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
            )
            true
        } catch (_: IllegalStateException) {
            false
        } catch (_: SecurityException) {
            false
        }

    companion object {
        const val ACTION_PAUSE = "com.learnrun.tracking.PAUSE"
        const val ACTION_RESUME = "com.learnrun.tracking.RESUME"
        private const val WAKE_LOCK_TAG = "learnrun:run-tracking"
        private const val NOTIFY_INTERVAL_MS = 10_000L

        // 6시간 넘는 달리기는 없다고 보고 그 뒤에는 시스템이 놓게 한다.
        private const val MAX_WAKE_MS = 8 * 60 * 60_000L

        /** 시작 버튼 처리 직후(앱이 보이는 상태) 부른다. */
        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, RunTrackingService::class.java))
        }
    }
}
