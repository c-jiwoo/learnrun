package com.learnrun.wear.ui

import android.content.Context
import android.os.VibrationEffect
import android.os.Vibrator
import com.learnrun.wear.run.WearHaptic

/**
 * 페이스 안내 진동(S15P31E104-622). 휴대폰+워치 달리는 중 휴대폰이 빠름·느림·범위 안 음성 안내를 낼 때 함께 울린다.
 * 같은 안내를 다시 내지 않는 규칙은 휴대폰 006 PaceCoach가 지킨다. 워치는 받은 신호마다 한 번 울린다.
 */
class WearHaptics(
    context: Context,
) {
    private val vibrator: Vibrator? = context.applicationContext.getSystemService(Vibrator::class.java)

    fun vibrate(haptic: WearHaptic) {
        val vibrator = vibrator?.takeIf { it.hasVibrator() } ?: return
        vibrator.vibrate(VibrationEffect.createWaveform(timings(haptic), -1))
    }

    companion object {
        // 초안 값(ms, [대기, 진동, 쉼, 진동, ...]). 실기기에서 손목으로 구별되는지 확인한 뒤 조정한다.

        /** 빠름(초반 천천히 포함): 짧게 세 번. */
        val FAST_TIMINGS = longArrayOf(0, 120, 100, 120, 100, 120)

        /** 느림: 짧게 한 번 뒤 길게 한 번. */
        val SLOW_TIMINGS = longArrayOf(0, 120, 150, 500)

        /** 범위 안(복귀 포함): 길게 한 번. */
        val IN_RANGE_TIMINGS = longArrayOf(0, 500)

        fun timings(haptic: WearHaptic): LongArray =
            when (haptic) {
                WearHaptic.FAST -> FAST_TIMINGS
                WearHaptic.SLOW -> SLOW_TIMINGS
                WearHaptic.IN_RANGE -> IN_RANGE_TIMINGS
            }
    }
}
