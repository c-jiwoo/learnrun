package com.learnrun.core.domain.watch

/** 잔량을 모르면 0%로 바꾸지 않는다. 013의 20% 미만 안내는 시작을 차단하지 않는다. */
object WatchBatteryPolicy {
    const val LOW_THRESHOLD_PERCENT = 20

    fun validPercent(value: Int?): Int? = value?.takeIf { it in 0..100 }

    fun isLow(value: Int?): Boolean = validPercent(value)?.let { it < LOW_THRESHOLD_PERCENT } == true
}
