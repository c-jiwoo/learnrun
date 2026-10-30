package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.domain.tracking.WatchLiveSample
import com.learnrun.core.domain.watch.WatchStatus
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

// 이어 달리기 뒤 케이던스 무효 판정(FR-013)과 워치 심박 기록.
class CadenceTrackerTest {
    private val second = 1_000_000_000L
    private val start = Instant.parse("2026-10-20T00:00:00Z")

    private fun watchTracker(restored: Tracking? = null) =
        CadenceTracker(RunMode.PHONE_WATCH, phoneSensorAvailable = true, TrackingRuleConfig.DEFAULT, restored, stepBase = null).apply {
            onWatchStatus(WatchStatus.CONNECTED)
        }

    /** [fromSecond]~[toSecond]초를 1초씩 tick한다. 매초 워치 값 [spm]·150bpm을 새로 보낸다. */
    private fun CadenceTracker.run(
        fromSecond: Long,
        toSecond: Long,
        spm: Double,
        excluded: Boolean,
    ) {
        for (s in fromSecond..toSecond) {
            onWatch(WatchLiveSample(s * second, spm, 150))
            tick(s * second, start.plusSeconds(s), excluded)
        }
    }

    @Test
    fun `이어 달리면 판정 제외 구간 표본은 무효 계산에 다시 들어가지 않는다`() {
        val first = watchTracker()
        // 50초는 176SPM으로 달리고, 이어서 50초는 멈춰 있어 100SPM 값이 판정 제외로 들어온다.
        first.run(1, 50, spm = 176.0, excluded = false)
        first.run(51, 100, spm = 100.0, excluded = true)
        assertEquals(true, first.valid)

        val resumed = watchTracker(Tracking.empty().copy(cadenceSamples = first.samples.toList()))

        assertEquals(true, resumed.valid)
    }

    @Test
    fun `워치 심박은 새 값이 올 때만 남긴다`() {
        val tracker = watchTracker()
        tracker.onWatch(WatchLiveSample(0, 176.0, 150))
        for (s in 1L..4L) tracker.tick(s * second, start.plusSeconds(s), excluded = false)
        assertEquals(1, tracker.heartRateSamples!!.size)
        assertEquals(150, tracker.currentHeartRate)

        tracker.onWatch(WatchLiveSample(5 * second, 176.0, 152))
        tracker.tick(5 * second, start.plusSeconds(5), excluded = false)

        assertEquals(listOf(150, 152), tracker.heartRateSamples!!.map { it.bpm })
    }

    @Test
    fun `실제 연결이 30초 넘게 끊기면 표시하고 다시 이어져도 안내 이력은 유지한다`() {
        val tracker = watchTracker()
        tracker.run(1, 10, spm = 176.0, excluded = false)
        assertFalse(tracker.watchDisconnected)

        tracker.onWatchStatus(WatchStatus.DISCONNECTED)
        tracker.tick(10 * second, start.plusSeconds(10), excluded = false)

        for (s in 11L..40L) tracker.tick(s * second, start.plusSeconds(s), excluded = false)
        assertFalse(tracker.watchDisconnected)
        assertEquals(null, tracker.currentSpm)
        assertEquals(null, tracker.currentHeartRate)

        // 보관·지연 샘플이 들어와도 실제 끊김을 재연결로 바꾸지 않는다.
        tracker.onWatch(WatchLiveSample(40 * second, null, 151))
        tracker.tick(41 * second, start.plusSeconds(41), excluded = false)
        assertTrue(tracker.watchDisconnected)

        tracker.onWatchStatus(WatchStatus.CONNECTED)
        tracker.run(42, 60, spm = 176.0, excluded = false)
        assertTrue(tracker.watchDisconnected)
        assertEquals(WatchStatus.CONNECTED, tracker.watchStatus)
        assertEquals(150, tracker.currentHeartRate)
    }

    @Test
    fun `GPS 신호 불량 중에도 실제 워치 연결 불가는 끊김으로 센다`() {
        val tracker = watchTracker()
        tracker.run(1, 10, spm = 176.0, excluded = false)
        tracker.onWatchStatus(WatchStatus.DISCONNECTED)
        tracker.tick(10 * second, start.plusSeconds(10), excluded = true)

        for (s in 11L..41L) tracker.tick(s * second, start.plusSeconds(s), excluded = true, watchPaused = false)

        assertTrue(tracker.watchDisconnected)
    }

    @Test
    fun `사용자가 멈춘 동안 워치 값이 없어도 끊김으로 보지 않고 다시 달리면 새로 센다`() {
        val tracker = watchTracker()
        tracker.run(1, 10, spm = 176.0, excluded = false)
        tracker.onWatchStatus(WatchStatus.DISCONNECTED)

        for (s in 11L..100L) tracker.tick(s * second, start.plusSeconds(s), excluded = true, watchPaused = true)
        assertFalse(tracker.watchDisconnected)
        // 다시 달린 101초부터 새로 재므로 30초가 지난 131초까지는 끊김이 아니다.
        for (s in 101L..131L) tracker.tick(s * second, start.plusSeconds(s), excluded = false)
        assertFalse(tracker.watchDisconnected)

        tracker.tick(132 * second, start.plusSeconds(132), excluded = false)
        assertTrue(tracker.watchDisconnected)
    }

    @Test
    fun delayedWatchHeartRateKeepsMeasurementTimeAndIsNotStoredTwice() {
        val tracker = watchTracker()
        tracker.onWatch(WatchLiveSample(second, 176.0, 180))
        tracker.tick(10 * second, start.plusSeconds(10), excluded = false)
        tracker.tick(11 * second, start.plusSeconds(11), excluded = false)
        assertEquals(1, tracker.heartRateSamples!!.size)
        assertEquals(start.plusSeconds(1), tracker.heartRateSamples!!.single().at)
        assertEquals(null, tracker.currentHeartRate)
    }

    @Test
    fun `Data Layer가 연결됐으면 39초 지연된 측정과 센서 공백은 연결 끊김이 아니다`() {
        val tracker = watchTracker()
        tracker.onWatchStatus(WatchStatus.CONNECTED)
        tracker.onWatch(WatchLiveSample(0, 176.0, 150))
        for (s in 0L..39L) tracker.tick(s * second, start.plusSeconds(s), excluded = false)
        tracker.onWatch(WatchLiveSample(second, null, 152))
        tracker.tick(40 * second, start.plusSeconds(40), excluded = false)

        assertFalse(tracker.watchDisconnected)
        assertEquals(null, tracker.currentHeartRate)
        assertEquals(null, tracker.currentSpm)
        tracker.onWatch(WatchLiveSample(41 * second, 178.0, 154))
        tracker.tick(41 * second, start.plusSeconds(41), excluded = false)
        assertEquals(154, tracker.currentHeartRate)
    }

    @Test
    fun `실제 연결 상태를 한 번도 받지 못하면 센서 공백만으로 끊김이라고 하지 않는다`() {
        // 상태 Flow가 실패해 WatchStatus가 없는 경우다. 화면 꺼짐 때 센서 배치 지연이 수십 초~수 분이라
        // 센서 공백으로 대신 판정하면 연결된 워치를 끊겼다고 잘못 안내한다. 이때는 최근 심박 없음만 보인다.
        val tracker = CadenceTracker(RunMode.PHONE_WATCH, phoneSensorAvailable = true, TrackingRuleConfig.DEFAULT, null, stepBase = null)
        tracker.onWatch(WatchLiveSample(0, 176.0, 150))
        for (s in 0L..300L) tracker.tick(s * second, start.plusSeconds(s), excluded = false)

        assertEquals(null, tracker.watchStatus)
        assertFalse(tracker.watchDisconnected)
        assertEquals(null, tracker.currentHeartRate)
    }

    @Test
    fun `짧은 실제 끊김 뒤 재연결되면 이전 유예 시간을 이어 세지 않는다`() {
        val tracker = watchTracker()
        tracker.onWatchStatus(WatchStatus.DISCONNECTED)
        tracker.tick(0, start, excluded = false)
        tracker.tick(29 * second, start.plusSeconds(29), excluded = false)
        tracker.onWatchStatus(WatchStatus.CONNECTED)
        tracker.tick(40 * second, start.plusSeconds(40), excluded = false)
        tracker.onWatchStatus(WatchStatus.DISCONNECTED)
        tracker.tick(41 * second, start.plusSeconds(41), excluded = false)
        tracker.tick(70 * second, start.plusSeconds(70), excluded = false)
        assertFalse(tracker.watchDisconnected)
        tracker.tick(72 * second, start.plusSeconds(72), excluded = false)
        assertTrue(tracker.watchDisconnected)
    }

    @Test
    fun `심박과 케이던스가 따로 와도 도착 순서와 관계없이 각각 유지한다`() {
        for (heartRateFirst in listOf(true, false)) {
            val tracker = watchTracker()
            tracker.tick(0, start, excluded = false)
            val heartRate = WatchLiveSample(4 * second, null, 150)
            val cadence = WatchLiveSample(5 * second, 176.0, null)
            val events = if (heartRateFirst) listOf(heartRate, cadence) else listOf(cadence, heartRate)
            events.forEach(tracker::onWatch)

            tracker.tick(5 * second, start.plusSeconds(5), excluded = false)

            assertEquals(150, tracker.currentHeartRate)
            assertEquals(176.0, tracker.currentSpm)
            assertEquals(listOf(150), tracker.heartRateSamples!!.map { it.bpm })
            assertEquals(start.plusSeconds(4), tracker.heartRateSamples!!.single().at)
            assertEquals(176.0, tracker.samples.single().spm)
        }
    }

    @Test
    fun `tick 사이에 심박이 여러 번 와도 최신 측정값 하나만 한 번 저장한다`() {
        val tracker = watchTracker()
        tracker.onWatch(WatchLiveSample(3 * second, null, 152))
        tracker.onWatch(WatchLiveSample(second, null, 150))
        val untrusted = WatchLiveSample(2 * second, null, 250, trusted = false)
        tracker.onWatch(untrusted)
        tracker.onWatch(untrusted)
        tracker.onWatch(WatchLiveSample(3 * second, 176.0, null))

        tracker.tick(3 * second, start.plusSeconds(3), excluded = false)
        tracker.onWatch(untrusted)
        tracker.tick(4 * second, start.plusSeconds(4), excluded = false)

        val recorded = tracker.heartRateSamples!!
        assertEquals(listOf(152), recorded.map { it.bpm })
        assertEquals(listOf(start.plusSeconds(3)), recorded.map { it.at })
        assertEquals(listOf(true), recorded.map { it.trusted })
        assertEquals(152, tracker.currentHeartRate)
    }

    @Test
    fun `새 케이던스는 심박 유효 시간을 늘리지 않고 새 심박도 케이던스 유효 시간을 늘리지 않는다`() {
        val tracker = watchTracker()
        tracker.onWatch(WatchLiveSample(0, 176.0, 150))
        tracker.tick(0, start, excluded = false)
        tracker.onWatch(WatchLiveSample(4 * second, 178.0, null))
        tracker.tick(5 * second, start.plusSeconds(5), excluded = false)
        tracker.tick(6 * second, start.plusSeconds(6), excluded = false)
        assertEquals(null, tracker.currentHeartRate)
        assertEquals(178.0, tracker.currentSpm)

        tracker.onWatch(WatchLiveSample(9 * second, null, 152))
        tracker.tick(10 * second, start.plusSeconds(10), excluded = false)

        assertEquals(152, tracker.currentHeartRate)
        assertEquals(null, tracker.currentSpm)
        assertEquals(listOf(150, 152), tracker.heartRateSamples!!.map { it.bpm })
        assertEquals(1, tracker.samples.size)
    }

    @Test
    fun `늦게 도착한 과거 값은 최신 화면 값을 되돌리지 않는다`() {
        val tracker = watchTracker()
        tracker.tick(0, start, excluded = false)
        tracker.onWatch(WatchLiveSample(5 * second, 178.0, 152))
        tracker.onWatch(WatchLiveSample(second, 170.0, 150))
        tracker.tick(5 * second, start.plusSeconds(5), excluded = false)

        assertEquals(152, tracker.currentHeartRate)
        assertEquals(178.0, tracker.currentSpm)
        assertEquals(listOf(152), tracker.heartRateSamples!!.map { it.bpm })
    }

    @Test
    fun `미래 시각 심박은 시각이 될 때까지 보류하고 30초 넘게 늦은 심박은 실시간 저장에서 제외한다`() {
        val tracker = watchTracker()
        tracker.onWatch(WatchLiveSample(10 * second, null, 150))
        tracker.tick(5 * second, start.plusSeconds(5), excluded = false)
        assertEquals(null, tracker.currentHeartRate)
        assertTrue(tracker.heartRateSamples!!.isEmpty())

        tracker.tick(10 * second, start.plusSeconds(10), excluded = false)
        assertEquals(150, tracker.currentHeartRate)
        assertEquals(1, tracker.heartRateSamples!!.size)

        tracker.onWatch(WatchLiveSample(11 * second, null, 152))
        tracker.tick(42 * second, start.plusSeconds(42), excluded = false)
        assertEquals(null, tracker.currentHeartRate)
        assertEquals(listOf(150), tracker.heartRateSamples!!.map { it.bpm })
    }

    @Test
    fun `심박만 계속 들어와도 워치 연결 끊김으로 보지 않는다`() {
        val tracker = watchTracker()
        for (s in 0L..60L) {
            tracker.onWatch(WatchLiveSample(s * second, null, 150))
            tracker.tick(s * second, start.plusSeconds(s), excluded = false)
        }
        assertFalse(tracker.watchDisconnected)
        assertEquals(null, tracker.currentSpm)
        assertEquals(61, tracker.heartRateSamples!!.size)
    }
}
