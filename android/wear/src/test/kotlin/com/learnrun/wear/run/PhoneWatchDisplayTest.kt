package com.learnrun.wear.run

import com.learnrun.wear.sensor.WearSensorSample
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PhoneWatchDisplayTest {
    @Test
    fun `측정 중 심박을 표시하고 케이던스 이벤트가 심박을 지우지 않는다`() {
        val display = PhoneWatchDisplay()
        display.sample(WearSensorSample(0, 140, null, true))
        assertNull(display.state.value)
        display.start()
        display.sample(WearSensorSample(0, 150, null, true))
        display.sample(WearSensorSample(1_000_000_000, null, 170.0, true))
        assertEquals(150, display.state.value!!.heartRateBpm)
        display.pause(true)
        assertTrue(display.state.value!!.paused)
        display.pause(false)
        assertFalse(display.state.value!!.paused)
        display.tick(6_000_000_000)
        assertNull(display.state.value!!.heartRateBpm)
        display.finish()
        assertNull(display.state.value)
        display.start()
        assertNull(display.state.value!!.heartRateBpm)
    }
}
