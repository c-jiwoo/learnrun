package com.learnrun.wear.run

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.domain.watch.WatchRunDisplaySnapshot
import com.learnrun.core.fixtures.watch.WatchScenarios
import com.learnrun.wear.connection.WearStartFailure
import com.learnrun.wear.sensor.WearSensorSample
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

class PhoneWatchDisplayTest {
    private fun snapshot(
        seq: Long = 1,
        at: Long = now,
    ) = WatchRunDisplaySnapshot(
        WatchScenarios.RUN_ID,
        seq,
        at,
        RunSessionState.RUNNING,
        60_000,
        200.0,
        300.0,
        null,
        170.0,
        null,
        800.0,
        false,
        0.2,
        false,
    )

    @Test
    fun `거절한 무효 만료 미래 snapshot은 정상 메시지의 순서 기준을 바꾸지 않는다`() {
        val rejected =
            listOf(
                snapshot(100).copy(goalProgress = 2.0),
                snapshot(100).copy(state = RunSessionState.FINISHING),
                snapshot(100).copy(protocolVersion = "2.0"),
                snapshot(100).copy(runId = Id(UUID.randomUUID())),
                snapshot(100, -WatchRunDisplaySnapshot.FRESHNESS_NANOS - 1),
                snapshot(100, WatchRunDisplaySnapshot.FUTURE_TOLERANCE_NANOS + 1),
            )
        // 만료 사례도 생성 시각 자체는 유효하도록 현재 워치 시각을 뒤로 옮긴다.
        now = WatchRunDisplaySnapshot.FRESHNESS_NANOS + 1
        for (invalid in rejected) {
            display.start(runId = WatchScenarios.RUN_ID)
            display.update(snapshot())
            display.update(invalid.copy(watchGeneratedAtNanos = invalid.watchGeneratedAtNanos + now))
            assertEquals(
                1L,
                display.state.value!!
                    .display!!
                    .seq,
            )
            display.update(snapshot(2).copy(distanceMeters = 250.0))
            assertEquals(
                2L,
                display.state.value!!
                    .display!!
                    .seq,
            )
            assertEquals(
                250.0,
                display.state.value!!
                    .display!!
                    .distanceMeters,
            )
        }
    }

    @Test
    fun `다른 기록과 중복 역순 및 종료 뒤 표시는 무시한다`() {
        display.update(snapshot())
        assertNull(display.state.value)
        display.start(runId = WatchScenarios.RUN_ID)
        display.update(snapshot().copy(runId = Id(UUID.randomUUID())))
        assertNull(display.state.value!!.display)
        display.update(snapshot(2))
        display.update(snapshot(1).copy(distanceMeters = 1.0))
        display.update(snapshot(2).copy(distanceMeters = 2.0))
        assertEquals(
            200.0,
            display.state.value!!
                .display!!
                .distanceMeters,
        )
        display.finish()
        display.update(snapshot(3))
        assertNull(display.state.value)
        display.start(runId = WatchScenarios.RUN_ID)
        assertNull(display.state.value!!.display)
    }

    @Test
    fun `휴대폰 지표는 생성 시각으로 만료되고 시각 보정한 로컬 심박은 남는다`() {
        display.start(runId = WatchScenarios.RUN_ID)
        display.update(snapshot())
        now = WatchRunDisplaySnapshot.FRESHNESS_NANOS
        display.tick()
        assertEquals(
            0.2,
            display.state.value!!
                .display!!
                .goalProgress,
        )
        now += 1
        display.sample(heartRate(now + 9_000_000L, 150))
        assertNull(display.state.value!!.display)
        assertEquals(150, bpm)
        display.update(snapshot(2, 0))
        assertNull(display.state.value!!.display)
        display.update(snapshot(3))
        assertEquals(
            200.0,
            display.state.value!!
                .display!!
                .distanceMeters,
        )
    }

    @Test
    fun `잘못된 값과 너무 먼 미래는 표시하지 않고 일시정지는 휴대폰을 따른다`() {
        display.start(runId = WatchScenarios.RUN_ID)
        display.update(snapshot().copy(goalProgress = 2.0))
        assertNull(display.state.value!!.display)
        display.update(snapshot(2, WatchRunDisplaySnapshot.FUTURE_TOLERANCE_NANOS + 1))
        assertNull(display.state.value!!.display)
        display.update(snapshot(3).copy(state = RunSessionState.PAUSED))
        assertTrue(display.state.value!!.paused)
        display.pause(false)
        assertFalse(display.state.value!!.paused)
        display.fail(WearStartFailure.SENSOR_START)
        display.update(snapshot(4))
        assertNull(display.state.value)
    }

    @Test
    fun `시작 ACK 실패 안내가 켜져도 심박 게이지와 기준을 유지한다`() {
        display.start(200)
        display.sample(heartRate(0, 150))
        display.startAckDelivered(false)
        display.pause(true)
        display.tick()
        assertTrue(display.state.value!!.startAckFailed)
        assertEquals(200, display.state.value!!.maxHeartRateBpm)
        assertEquals(0.75f, display.state.value!!.heartRateProgress)
    }

    @Test
    fun `시작 실패로 기준을 지우고 다음 시작은 실패 안내 없이 새 기준을 쓴다`() {
        display.start(200)
        display.sample(heartRate(0, 150))
        display.fail(WearStartFailure.SENSOR_START)
        assertNull(display.state.value)
        display.start(180)
        assertNull(display.failure.value)
        assertNull(display.state.value!!.heartRateProgress)
        assertEquals(180, display.state.value!!.maxHeartRateBpm)
        assertFalse(display.state.value!!.startAckFailed)
    }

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
    fun `시작 실패 이유는 준비 안내와 구분해 남고 새 시작 때 지운다`() {
        display.start()
        display.fail(WearStartFailure.CALLBACK_REGISTRATION)
        assertNull(display.state.value)
        assertEquals(WearStartFailure.CALLBACK_REGISTRATION, display.failure.value)
        display.finish()
        assertEquals(WearStartFailure.CALLBACK_REGISTRATION, display.failure.value)
        display.clearFailure()
        assertNull(display.failure.value)
        display.fail(WearStartFailure.SENSOR_START)
        display.start()
        assertNull(display.failure.value)
    }

    @Test
    fun `시작 ACK만 실패하면 측정 표시를 지우지 않고 경고를 유지한다`() {
        display.start()
        display.startAckDelivered(false)
        display.sample(heartRate(0, 150))
        assertTrue(display.state.value!!.startAckFailed)
        assertEquals(150, bpm)
        display.startAckDelivered(true)
        assertFalse(display.state.value!!.startAckFailed)
        display.finish()
        display.startAckDelivered(false)
        assertNull(display.state.value)
    }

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
    fun `미세하게 앞선 센서 시각은 수신 직후에도 심박과 링을 지우지 않는다`() {
        for (skewMs in listOf(1L, 9L, 10L)) {
            now = 1_000_000_000L
            display.start(200)
            display.sample(heartRate(now - 1_000_000L, 140))

            display.sample(heartRate(now + skewMs * 1_000_000L, 150))
            assertEquals(150, bpm)
            assertEquals(0.75f, display.state.value!!.heartRateProgress)
            display.tick()
            assertEquals(150, bpm)
        }
    }

    @Test
    fun `앞선 시각을 보정해도 수신 후 5초를 넘겨 심박을 유지하지 않는다`() {
        display.start()
        display.sample(heartRate(9_000_000L, 150))

        now = recentNanos
        display.tick()
        assertEquals(150, bpm)
        now++
        display.tick()
        assertNull(bpm)
    }

    @Test
    fun `허용 오차를 넘는 미래 표본은 정상 심박을 지우거나 후속 수신을 막지 않는다`() {
        display.start()
        display.sample(heartRate(0, 140))
        now = 1_000_000_000L

        display.sample(heartRate(now + 10_000_001L, 180))
        assertEquals(140, bpm)
        display.sample(heartRate(now, 150))
        assertEquals(150, bpm)
    }

    @Test
    fun `큰 미래 표본을 거절해도 이전 심박의 만료를 늦추지 않는다`() {
        display.start()
        display.sample(heartRate(0, 140))
        now = recentNanos + 1

        display.sample(heartRate(now + 1_000_000_000L, 180))
        assertNull(bpm)
        display.sample(heartRate(now, 150))
        assertEquals(150, bpm)
    }

    @Test
    fun `표시 시각 보정 후에도 원래 센서 시각보다 오래된 표본은 무시한다`() {
        display.start()
        display.sample(heartRate(9_000_000L, 150))
        now = 10_000_000L

        display.sample(heartRate(8_000_000L, 120))
        assertEquals(150, bpm)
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
