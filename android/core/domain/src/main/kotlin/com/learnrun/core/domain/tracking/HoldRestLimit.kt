package com.learnrun.core.domain.tracking

import kotlin.math.ceil

/**
 * 버티기 여정의 쉬는 시간 제한(FR-044, 2026-11-12). 멈춤(판정 제외)이나 일시정지가 [limitMs] 이어지면 러닝을 끝낸다.
 * 휴대폰 엔진과 워치 단독 엔진이 같이 쓴다. 쉰 시간은 부르는 쪽이 재서 [update]에 넘기고, 쉬고 있지 않으면 null을 넘긴다.
 * 목표를 채운 뒤에는 부르는 쪽이 null을 넘겨 적용하지 않는다.
 */
class HoldRestLimit(
    val enabled: Boolean,
    private val limitMs: Long,
    private val countdownFrom: Int,
) {
    /** 쉬는 동안 한 번씩 나오는 알림. 한 번의 [update]에 하나만 나온다. */
    sealed interface Alert {
        /** 쉬기 시작했다. "30초 넘게 멈추면 러닝을 마쳐요"와 진동. */
        data object Started : Alert

        /** 자동 종료까지 [seconds]초 남았다. 숫자만 읽고 진동한다. */
        data class Countdown(
            val seconds: Int,
        ) : Alert

        /** 제한 시간이 지났다. 러닝을 끝낸다. */
        data object TimedOut : Alert
    }

    private var announced = false
    private var lastSeconds: Int? = null
    private var timedOut = false

    /** 자동 종료까지 남은 시간. 쉬고 있지 않거나 적용 대상이 아니면 null. */
    fun remainingMs(restedMs: Long?): Long? {
        if (!enabled || restedMs == null) return null
        return (limitMs - restedMs).coerceAtLeast(0)
    }

    /** 1초 tick마다 부른다. 같은 쉬는 구간에서는 시작·숫자·종료를 각각 한 번만 낸다. 늦게 불려도 지난 숫자는 내지 않는다. */
    fun update(restedMs: Long?): Alert? {
        val remaining = remainingMs(restedMs)
        if (remaining == null) {
            announced = false
            lastSeconds = null
            timedOut = false
            return null
        }
        if (remaining <= 0) {
            if (timedOut) return null
            timedOut = true
            return Alert.TimedOut
        }
        if (!announced) {
            announced = true
            return Alert.Started
        }
        val seconds = ceil(remaining / SECOND_MS.toDouble()).toInt()
        if (seconds > countdownFrom || lastSeconds?.let { seconds >= it } == true) return null
        lastSeconds = seconds
        return Alert.Countdown(seconds)
    }

    companion object {
        private const val SECOND_MS = 1_000L

        /** 버티기 여정의 스테이지 러닝에만 켠다. [tracker]의 [RestRule.LIMITED]와 같은 조건이다. */
        fun forRun(
            tracker: ContinuousMovingTracker,
            config: TrackingRuleConfig,
        ): HoldRestLimit = HoldRestLimit(tracker.restRule == RestRule.LIMITED, config.holdRestLimitMs, config.holdRestCountdownFrom)
    }
}
