package com.learnrun.core.data.watch

import com.google.android.gms.wearable.DataMap
import com.learnrun.core.domain.watch.WatchBatteryPolicy

/** 상태 DataItem의 선택 잔량 키. 키 누락과 실제 0%를 구분한다. */
object WatchStatusBatteryCodec {
    fun read(map: DataMap): Int? =
        WatchBatteryPolicy.validPercent(
            if (map.containsKey(WatchDataLayerPaths.KEY_BATTERY_PERCENT)) {
                map.getInt(WatchDataLayerPaths.KEY_BATTERY_PERCENT)
            } else {
                null
            },
        )

    fun write(
        map: DataMap,
        percent: Int?,
    ) {
        val valid = WatchBatteryPolicy.validPercent(percent)
        if (valid == null) {
            map.remove(WatchDataLayerPaths.KEY_BATTERY_PERCENT)
        } else {
            map.putInt(WatchDataLayerPaths.KEY_BATTERY_PERCENT, valid)
        }
    }
}
