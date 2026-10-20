package com.learnrun.feature.tracking.service

import android.content.Intent
import androidx.lifecycle.LifecycleService

/** 위치 foreground service. 엔진 수명·wake lock·알림은 T041에서 붙인다. */
class RunTrackingService : LifecycleService() {
    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        super.onStartCommand(intent, flags, startId)
        return START_NOT_STICKY
    }
}
