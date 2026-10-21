package com.learnrun.wear.sensor

import android.app.Service
import android.content.Intent
import android.os.IBinder

/**
 * Health Services 운동 세션이 실행되는 동안 프로세스 수명을 유지하는 foreground service다.
 *
 * 세션 시작·알림·센서 연결은 US2에서 구현한다. Setup 단계에서는 manifest가 실제 클래스를
 * 가리키도록 수명주기 경계만 제공하며, 직접 시작되면 작업 없이 종료한다.
 */
class WearExerciseService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        stopSelf(startId)
        return START_NOT_STICKY
    }
}
