package com.learnrun.wear.ui

import android.content.Context
import android.os.VibrationEffect
import android.os.Vibrator
import com.learnrun.wear.run.WearHaptic

/**
 * 페이스 상태 진동(013 FR-024, US6-4). "빠름"은 짧게 세 번, "범위 안"은 길게 한 번이다.
 * 같은 진동을 60초 안에 반복하지 않는 규칙은 006 PaceCoach가 지킨다.
 */
class WearHaptics(
    context: Context,
) {
    private val vibrator: Vibrator? = context.applicationContext.getSystemService(Vibrator::class.java)

    fun vibrate(haptic: WearHaptic) {
        val vibrator = vibrator?.takeIf { it.hasVibrator() } ?: return
        val timings =
            when (haptic) {
                WearHaptic.FAST -> longArrayOf(0, 120, 100, 120, 100, 120)

                WearHaptic.IN_RANGE -> longArrayOf(0, 500)

                // 버티기 쉬는 시간 제한(006 FR-044): 쉬기 시작은 길게 두 번, 남은 5초부터 초마다 짧게, 자동 종료는 길게 한 번.
                WearHaptic.REST_STARTED -> longArrayOf(0, 400, 150, 400)

                WearHaptic.REST_COUNTDOWN -> longArrayOf(0, 120)

                WearHaptic.REST_TIMED_OUT -> longArrayOf(0, 800)
            }
        vibrator.vibrate(VibrationEffect.createWaveform(timings, -1))
    }
}
