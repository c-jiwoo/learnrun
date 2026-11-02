package com.learnrun.wear.run

import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.wear.sensor.WearSensorSample
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PhoneWatchDisplayTest {
    @Test
    fun `현재 심박으로 링을 갱신하고 오래된 심박은 링도 비운다`() {
        display.start(200)
        assertNull(display.state.value!!.heartRateProgress)
        display.sample(heartRate(0, 150))
        assertEquals(0.75f, display.state.value!!.heartRateProgress)
        display.pause(true)
        assertEquals(0.75f, display.state.value!!.heartRateProgress)
        now = recentNanos + 1
        display.tick()
        assertNull(display.state.value!!.heartRateProgress)
        assertEquals(200, display.state.value!!.maxHeartRateBpm)
    }

    @Test
    fun `신뢰 못 하는 심박은 링을 채우지 않고 새 시작은 이전 최대값을 지운다`() {
        display.start(200)
        display.sample(WearSensorSample(0, 150, null, false))
        assertNull(display.state.value!!.heartRateProgress)
        display.finish()
        display.start()
        display.sample(heartRate(0, 150))
        assertNull(display.state.value!!.maxHeartRateBpm)
        assertNull(display.state.value!!.heartRateProgress)
    }

    private var now = 0L
    private val display = PhoneWatchDisplay { now }
    private val recentNanos = TrackingRuleConfig.DEFAULT.heartRateRecentMs * 1_000_000L

    private fun heartRate(
        at: Long,
        bpm: Int,
    ) = WearSensorSample(at, bpm, null, true)

    private val bpm: Int?
        get() = display.state.value!!.heartRateBpm

    @Test
    fun `측정을 시작하기 전 샘플은 표시하지 않는다`() {
        display.sample(heartRate(0, 140))

        assertNull(display.state.value)
    }

    @Test
    fun `측정 중 심박을 표시하고 케이던스만 있는 샘플은 심박을 지우지 않는다`() {
        display.start()
        display.sample(heartRate(0, 150))
        now = 1_000_000_000
        display.sample(WearSensorSample(now, null, 170.0, true))

        assertEquals(150, bpm)
    }

    @Test
    fun `일시정지 상태를 표시한다`() {
        display.start()

        display.pause(true)
        assertTrue(display.state.value!!.paused)
        display.pause(false)
        assertFalse(display.state.value!!.paused)
    }

    @Test
    fun `유효 시간 경계까지는 표시하고 넘으면 지운다`() {
        display.start()
        display.sample(heartRate(0, 150))

        now = recentNanos
        display.tick()
        assertEquals(150, bpm)

        now = recentNanos + 1
        display.tick()
        assertNull(bpm)
    }

    @Test
    fun `유효 시간을 넘겨 늦게 도착한 샘플은 받는 즉시 지운 값으로 둔다`() {
        display.start()
        now = recentNanos + 1_000_000_000

        display.sample(heartRate(0, 150))

        assertNull(bpm)
    }

    @Test
    fun `유효 시간 안에 늦게 도착한 샘플은 표시한다`() {
        display.start()
        now = recentNanos

        display.sample(heartRate(0, 150))

        assertEquals(150, bpm)
    }

    @Test
    fun `이미 받은 샘플보다 이른 시각의 샘플은 무시한다`() {
        display.start()
        now = 2_000_000_000
        display.sample(heartRate(2_000_000_000, 150))

        display.sample(heartRate(1_000_000_000, 120))

        assertEquals(150, bpm)
    }

    @Test
    fun `종료하면 표시를 지우고 다시 시작하면 이전 심박을 보이지 않는다`() {
        display.start()
        display.sample(heartRate(0, 150))

        display.finish()
        assertNull(display.state.value)

        display.start()
        assertNull(bpm)
    }
}
