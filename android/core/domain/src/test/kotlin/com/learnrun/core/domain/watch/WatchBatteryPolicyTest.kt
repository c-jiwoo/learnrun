package com.learnrun.core.domain.watch

import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.prerun.model.PreRunScreenMode
import com.learnrun.core.domain.prerun.model.PreRunState
import com.learnrun.core.domain.prerun.model.RunModeSummary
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

    @Test
    fun `낮은 잔량 안내는 워치만에 표시하고 다른 방식에는 표시하지 않는다`() {
        for (mode in RunMode.entries) {
            val state =
                PreRunState(
                    PreRunScreenMode.STAGE,
                    runModeSummary = RunModeSummary(mode, null, true, false),
                    watchBatteryPercent = 19,
                )
            if (mode == RunMode.WATCH) assertTrue(state.watchBatteryLow) else assertFalse(state.watchBatteryLow)
        }
    }
}
