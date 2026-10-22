package com.learnrun.core.domain.report.judge

import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.report.MinutePace
import com.learnrun.core.fixtures.report.ReportTracks
import com.learnrun.core.fixtures.report.ReportTracks.Leg
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Instant

// T018: 범위 안 시간 비율(research 2절, FR-001·FR-003).
class InRangeRatioCalculatorTest {
    private val range = PaceRange(fastSecPerKm = 360.0, slowSecPerKm = 420.0)
    private val start = Instant.parse("2026-10-20T06:00:00Z")

    /** [seconds]초 동안 [paceSecPerKm]로 간 창. [gapPace]가 있으면 GAP 거리를 그 페이스로 둔다. */
    private fun window(
        paceSecPerKm: Double?,
        seconds: Long = 60,
        gapPace: Double? = null,
    ) = MinutePace(
        startAt = start,
        endAt = start.plusSeconds(seconds),
        movingMs = seconds * 1_000,
        distanceMeters = paceSecPerKm?.let { seconds * 1_000.0 / it } ?: 0.0,
        gapDistanceMeters = gapPace?.let { seconds * 1_000.0 / it },
    )

    @Test
    fun `범위 안 창 시간 합을 판정 창 시간 합으로 나눈다`() {
        val windows = List(22) { window(390.0) } + List(2) { window(330.0) } + window(450.0)

        val result = InRangeRatioCalculator.calculate(windows, range)

        assertEquals(0.88, result.ratio!!, 1e-12)
        assertEquals(1_320_000L, result.inRangeMs)
        assertEquals(1_500_000L, result.judgedMs)
        assertEquals(120_000L, result.fastOutMs)
        assertEquals(60_000L, result.slowOutMs)
        assertEquals(88, result.displayPercent)
    }

    @Test
    fun `범위 경계 fast·slow 페이스는 범위 안이다`() {
        val result = InRangeRatioCalculator.calculate(listOf(window(360.0), window(420.0)), range)

        assertEquals(1.0, result.ratio)
    }

    @Test
    fun `창 시간으로 가중한다 마지막 짧은 창은 실제 길이만큼 센다`() {
        val windows = List(13) { window(390.0) } + window(390.0, seconds = 55) + List(6) { window(450.0) } + window(450.0, seconds = 5)

        val result = InRangeRatioCalculator.calculate(windows, range)

        assertEquals(835_000L, result.inRangeMs)
        assertEquals(1_200_000L, result.judgedMs)
        assertEquals(0.6958, result.ratio!!, 1e-4)
        assertEquals(69, result.displayPercent)
    }

    @Test
    fun `GAP 거리가 있으면 GAP 페이스로 판정한다`() {
        // 원 페이스 450초는 느리지만 오르막이라 GAP 페이스는 390초다.
        val result = InRangeRatioCalculator.calculate(listOf(window(450.0, gapPace = 390.0), window(390.0, gapPace = 450.0)), range)

        assertEquals(60_000L, result.inRangeMs)
        assertEquals(60_000L, result.slowOutMs)
        assertEquals(0.5, result.ratio)
    }

    @Test
    fun `거리를 알 수 없는 창은 분자 분모 모두에서 뺀다`() {
        val result = InRangeRatioCalculator.calculate(listOf(window(390.0), window(null), window(450.0)), range)

        assertEquals(120_000L, result.judgedMs)
        assertEquals(0.5, result.ratio)
    }

    @Test
    fun `판정 창 시간이 0이면 비율은 null이다`() {
        val empty = InRangeRatioCalculator.calculate(emptyList(), range)
        val noDistance = InRangeRatioCalculator.calculate(listOf(window(null)), range)

        assertNull(empty.ratio)
        assertEquals(0L, empty.judgedMs)
        assertNull(empty.displayPercent)
        assertNull(noDistance.ratio)
        assertEquals(0L, noDistance.judgedMs)
    }

    @Test
    fun `화면 백분율은 내림한다`() {
        assertEquals(69, InRangeRatioCalculator.displayPercent(0.6958))
        assertEquals(69, InRangeRatioCalculator.displayPercent(0.6999))
        assertEquals(70, InRangeRatioCalculator.displayPercent(0.70))
        // 0.29 × 100 = 28.999…라 그대로 내리면 28이 된다.
        assertEquals(29, InRangeRatioCalculator.displayPercent(0.29))
        assertEquals(57, InRangeRatioCalculator.displayPercent(0.57))
        assertEquals(0, InRangeRatioCalculator.displayPercent(0.0))
        assertEquals(100, InRangeRatioCalculator.displayPercent(1.0))
    }

    @Test
    fun `경로에서 바로 계산하면 일시정지 멈춤을 빼고 끊김에서 창을 끊는다`() {
        // 0~120초 390, 120~180초 자동 일시정지(제자리), 180~240초 STOPPED_EXCLUDED(제자리), 240~300초 450, 300~310초 신호 불량, 310~370초 390.
        val route =
            ReportTracks.route(
                start,
                listOf(
                    Leg(120, 390.0),
                    Leg(60, null),
                    Leg(60, null),
                    Leg(60, 450.0),
                    Leg(10, 390.0, emitPoints = false),
                    Leg(60, 390.0),
                ),
            )
        val pauses = listOf(ReportTracks.pause(start, 120, 180, PauseKind.AUTO))
        val segments =
            listOf(
                ReportTracks.segment(0, start, TrackSegmentKind.STOPPED_EXCLUDED, 180, 240),
                ReportTracks.segment(1, start, TrackSegmentKind.SIGNAL_LOST, 300, 310),
            )

        val result = InRangeRatioCalculator.calculate(route, pauses, segments, gapDistances = null, targetPace = range)

        assertEquals(240_000L, result.judgedMs)
        assertEquals(180_000L, result.inRangeMs)
        assertEquals(60_000L, result.slowOutMs)
        assertEquals(0.75, result.ratio!!, 1e-9)
    }
}
