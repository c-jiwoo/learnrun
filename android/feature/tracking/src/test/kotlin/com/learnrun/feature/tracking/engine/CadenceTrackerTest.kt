package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.domain.tracking.WatchLiveSample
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
        CadenceTracker(RunMode.PHONE_WATCH, phoneSensorAvailable = true, TrackingRuleConfig.DEFAULT, restored, stepBase = null)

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
    fun `워치 값이 30초 넘게 끊기면 끊김을 표시하고 다시 이어져도 유지한다`() {
        val tracker = watchTracker()
        tracker.run(1, 10, spm = 176.0, excluded = false)
        assertFalse(tracker.watchDisconnected)

        for (s in 11L..40L) tracker.tick(s * second, start.plusSeconds(s), excluded = false)
        assertFalse(tracker.watchDisconnected)
        assertEquals(null, tracker.currentSpm)
        assertEquals(null, tracker.currentHeartRate)

        tracker.tick(41 * second, start.plusSeconds(41), excluded = false)
        assertTrue(tracker.watchDisconnected)

        tracker.run(42, 60, spm = 176.0, excluded = false)
        assertTrue(tracker.watchDisconnected)
        assertEquals(150, tracker.currentHeartRate)
    }

    @Test
    fun `GPS 신호 불량 중에도 워치 값이 끊기면 끊김으로 센다`() {
        val tracker = watchTracker()
        tracker.run(1, 10, spm = 176.0, excluded = false)

        for (s in 11L..41L) tracker.tick(s * second, start.plusSeconds(s), excluded = true, watchPaused = false)

        assertTrue(tracker.watchDisconnected)
    }

    @Test
    fun `사용자가 멈춘 동안 워치 값이 없어도 끊김으로 보지 않고 다시 달리면 새로 센다`() {
        val tracker = watchTracker()
        tracker.run(1, 10, spm = 176.0, excluded = false)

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
}
