package com.learnrun.feature.tracking.engine

import android.content.Context
import android.os.VibrationEffect
import android.os.Vibrator
import com.learnrun.core.domain.tracking.HoldRestLimit

/**
 * 버티기 쉬는 시간 제한 알림을 진동으로 낸다(006 FR-044). 음성을 껐거나 통화 중이어도 주머니 속에서 알 수 있게 음성과 따로 울린다.
 * 엔진은 알림 종류만 넘기고 진동 길이는 여기서 정한다.
 */
fun interface RunHaptics {
    fun vibrate(alert: HoldRestLimit.Alert)

    companion object {
        /** 진동하지 않는다. JVM 테스트와 진동기가 없는 구성에서 쓴다. */
        val NONE = RunHaptics { }
    }
}

/** 기기 진동기로 울린다. 진동기가 없으면 아무것도 하지 않는다. */
class VibratorRunHaptics(
    context: Context,
) : RunHaptics {
    private val vibrator: Vibrator? = context.applicationContext.getSystemService(Vibrator::class.java)

    override fun vibrate(alert: HoldRestLimit.Alert) {
        val vibrator = vibrator?.takeIf { it.hasVibrator() } ?: return
        val timings =
            when (alert) {
                // 쉬기 시작: 길게 두 번.
                HoldRestLimit.Alert.Started -> longArrayOf(0, 400, 150, 400)

                // 남은 5초부터: 초마다 짧게 한 번.
                is HoldRestLimit.Alert.Countdown -> longArrayOf(0, 120)

                // 자동 종료: 길게 한 번.
                HoldRestLimit.Alert.TimedOut -> longArrayOf(0, 800)
            }
        vibrator.vibrate(VibrationEffect.createWaveform(timings, -1))
    }
}
