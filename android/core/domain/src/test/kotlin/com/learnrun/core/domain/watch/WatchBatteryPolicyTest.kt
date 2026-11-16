package com.learnrun.core.domain.watch

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WatchBatteryPolicyTest {
    @Test
    fun `20퍼센트 미만만 안내하고 미보고와 범위 밖 값은 알 수 없음이다`() {
        assertTrue(WatchBatteryPolicy.isLow(0))
        assertTrue(WatchBatteryPolicy.isLow(19))
        assertFalse(WatchBatteryPolicy.isLow(20))
        assertFalse(WatchBatteryPolicy.isLow(100))
        for (unknown in listOf(null, -1, 101, Int.MIN_VALUE)) {
            assertNull(WatchBatteryPolicy.validPercent(unknown))
            assertFalse(WatchBatteryPolicy.isLow(unknown))
        }
    }
}
