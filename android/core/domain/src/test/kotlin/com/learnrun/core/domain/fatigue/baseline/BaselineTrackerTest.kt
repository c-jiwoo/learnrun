package com.learnrun.core.domain.fatigue.baseline

import com.learnrun.core.domain.fatigue.FatigueRuleSet
import com.learnrun.core.domain.fatigue.MinuteMetric
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class BaselineTrackerTest {
    private val start = Instant.parse("2026-10-20T06:00:00Z")

    // 이동 시간 minute분부터 1분 창.
    private fun window(
        minute: Int,
        gapPace: Double? = 360.0,
        pace: Double? = gapPace ?: 360.0,
        cadence: Double? = 170.0,
    ) = MinuteMetric(
        startMovingMs = minute * 60_000L,
        endMovingMs = (minute + 1) * 60_000L,
        startedAt = start.plusSeconds(minute * 60L),
        endedAt = start.plusSeconds((minute + 1) * 60L),
        paceSecPerKm = pace,
        gapPaceSecPerKm = gapPace,
        cadenceSpm = cadence,
        heartRateBpm = null,
        heartRateSampleCount = 0,
    )

    @Test
    fun `8분 전에는 기준이 없다`() {
        val tracker = BaselineTracker()
        (0..6).forEach { assertNull(tracker.add(window(it))) }
    }

    @Test
    fun `시작 후 3분을 빼고 3분~8분 창 5개로 기준을 잡는다`() {
        val tracker = BaselineTracker()
        // 처음 3분은 일부러 빠르게 달린다. 기준에 들어가면 평균이 바뀐다.
        (0..2).forEach { tracker.add(window(it, gapPace = 300.0, cadence = 180.0)) }
        val paces = listOf(350.0, 355.0, 360.0, 365.0, 370.0)
        val cadences = listOf(168.0, 170.0, 172.0, 174.0, 176.0)
        var baseline: Baseline? = null
        paces.forEachIndexed { i, pace -> baseline = tracker.add(window(3 + i, gapPace = pace, cadence = cadences[i])) }

        assertNotNull(baseline)
        assertEquals(360.0, baseline!!.paceSecPerKm, 1e-9)
        assertEquals(172.0, baseline!!.cadenceSpm!!, 1e-9)
        assertEquals(20.0, baseline!!.paceRangeSecPerKm, 1e-9)
        assertEquals(5, baseline!!.windowCount)
        assertTrue(baseline!!.gapAvailable)
    }

    @Test
    fun `한 번 잡은 기준은 뒤 창이 와도 바뀌지 않는다`() {
        val tracker = BaselineTracker()
        (0..7).forEach { tracker.add(window(it)) }
        val first = tracker.baseline

        tracker.add(window(8, gapPace = 420.0, cadence = 150.0))

        assertEquals(first, tracker.baseline)
    }

    @Test
    fun `GAP이 없는 창이 있으면 원 페이스로 잡고 gapAvailable은 false다`() {
        val tracker = BaselineTracker()
        (0..6).forEach { tracker.add(window(it)) }
        tracker.add(window(7, gapPace = null, pace = 380.0))

        val baseline = tracker.baseline!!
        assertFalse(baseline.gapAvailable)
        assertEquals((360.0 * 4 + 380.0) / 5, baseline.paceSecPerKm, 1e-9)
    }

    @Test
    fun `케이던스가 없으면 케이던스 기준만 비운다`() {
        val tracker = BaselineTracker()
        (0..7).forEach { tracker.add(window(it, cadence = null)) }

        assertNull(tracker.baseline!!.cadenceSpm)
        assertEquals(360.0, tracker.baseline!!.paceSecPerKm, 1e-9)
    }

    @Test
    fun `기준 창이 3개보다 적으면 8분에 기준을 잡지 않고 뒤 창을 기다린다`() {
        val tracker = BaselineTracker()
        // 4~7분 신호 끊김으로 3분대·7분대 창 2개만 남았다.
        listOf(0, 1, 2, 3, 7).forEach { tracker.add(window(it, gapPace = 360.0)) }
        assertNull(tracker.baseline)

        val baseline = tracker.add(window(8, gapPace = 380.0, cadence = 166.0))

        assertNotNull(baseline)
        assertEquals(3, baseline!!.windowCount)
        assertEquals((360.0 + 360.0 + 380.0) / 3, baseline.paceSecPerKm, 1e-9)
        assertEquals(20.0, baseline.paceRangeSecPerKm, 1e-9)
        assertEquals((170.0 + 170.0 + 166.0) / 3, baseline.cadenceSpm!!, 1e-9)
    }

    @Test
    fun `페이스가 없는 창은 최소 창 수에 세지 않는다`() {
        val tracker = BaselineTracker()
        (0..5).forEach { tracker.add(window(it)) }
        // 6·7분 창은 위치를 잃어 페이스가 없다. 3·4·5분 창 3개로 기준을 잡는다.
        tracker.add(window(6, gapPace = null, pace = null))
        tracker.add(window(7, gapPace = null, pace = null))

        assertEquals(3, tracker.baseline!!.windowCount)
    }

    @Test
    fun `창이 끝내 모자라면 기준이 없다`() {
        val tracker = BaselineTracker()
        listOf(0, 1, 2, 3).forEach { tracker.add(window(it)) }
        (4..20).forEach { tracker.add(window(it, gapPace = null, pace = null)) }

        assertNull(tracker.baseline)
    }

    @Test
    fun `최소 창 수는 규칙 값을 따른다`() {
        val tracker = BaselineTracker(FatigueRuleSet.DEFAULT.copy(baselineMinWindows = 5))
        listOf(0, 1, 2, 3, 4, 5, 6).forEach { tracker.add(window(it)) }
        tracker.add(window(7, gapPace = null, pace = null))
        assertNull(tracker.baseline)

        tracker.add(window(8))

        assertEquals(5, tracker.baseline!!.windowCount)
    }
}
