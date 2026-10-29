package com.learnrun.core.data.watch

import com.google.android.gms.wearable.DataMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WatchStatusBatteryCodecTest {
    @Test
    fun `구형 DataMap의 키 누락은 0퍼센트가 아니다`() {
        assertNull(WatchStatusBatteryCodec.read(DataMap()))
    }

    @Test
    fun `범위 밖 잔량은 읽지 않는다`() {
        for (invalid in listOf(-1, 101, Int.MIN_VALUE)) {
            val map = DataMap().apply { putInt(WatchDataLayerPaths.KEY_BATTERY_PERCENT, invalid) }
            assertNull(WatchStatusBatteryCodec.read(map))
        }
    }

    @Test
    fun `실제 0퍼센트와 정상 잔량은 그대로 읽는다`() {
        for (percent in listOf(0, 19, 20, 100)) {
            val map = DataMap().apply { putInt(WatchDataLayerPaths.KEY_BATTERY_PERCENT, percent) }
            assertEquals(percent, WatchStatusBatteryCodec.read(map))
        }
    }

    @Test
    fun `워치 발행은 유효 잔량만 키에 넣고 휴대폰에서 같은 값으로 읽는다`() {
        for (percent in listOf(0, 19, 20, 100)) {
            val map = DataMap()
            WatchStatusBatteryCodec.write(map, percent)
            assertTrue(map.containsKey(WatchDataLayerPaths.KEY_BATTERY_PERCENT))
            assertEquals(percent, map.getInt(WatchDataLayerPaths.KEY_BATTERY_PERCENT))
            assertEquals(percent, WatchStatusBatteryCodec.read(map))
        }
    }

    @Test
    fun `미보고와 잘못된 잔량은 발행 키를 생략하고 다른 상태는 유지한다`() {
        for (unknown in listOf(null, -1, 101, Int.MIN_VALUE)) {
            val map = DataMap().apply { putBoolean(WatchDataLayerPaths.KEY_EXERCISE_PERMISSION, true) }
            WatchStatusBatteryCodec.write(map, unknown)
            assertFalse(map.containsKey(WatchDataLayerPaths.KEY_BATTERY_PERCENT))
            assertTrue(map.getBoolean(WatchDataLayerPaths.KEY_EXERCISE_PERMISSION))
            assertNull(WatchStatusBatteryCodec.read(map))
        }
    }
}
