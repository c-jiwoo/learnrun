package com.learnrun.wear.connection

import com.learnrun.core.domain.watch.WatchBatteryPolicy

/** 메인 스레드에서 사용한다. 마지막 유효 잔량은 현재 프로세스에서만 유지한다. */
internal class WearStatusPublication(
    private val readBatteryPercent: () -> Int?,
    private val send: (Int?) -> Unit,
) {
    private var lastValidPercent: Int? = null
    private var receivedBatteryBroadcast = false

    /** 화면 복귀·권한 변경은 잔량이 같아도 상태 전체를 올린다. */
    fun publish() {
        updateBattery()
        send(lastValidPercent)
    }

    /** 첫 sticky 방송은 항상 올리고, 이후에는 유효 잔량이 바뀔 때만 올린다. */
    fun publishBatteryChange() {
        val previous = lastValidPercent
        updateBattery()
        if (!receivedBatteryBroadcast || previous != lastValidPercent) {
            send(lastValidPercent)
            receivedBatteryBroadcast = true
        }
    }

    private fun updateBattery() {
        WatchBatteryPolicy.validPercent(readBatteryPercent())?.let { lastValidPercent = it }
    }
}
