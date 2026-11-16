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

// T018·T108: 범위 안 시간 비율(research 2절, FR-001·FR-003).
class InRangeRatioCalculatorTest {
    private val raw = JudgementWindowRules.RAW
    private val rules =
        JudgementWindowRules(
            startExcludeMs = 180_000,
            smoothingWindows = 3,
            slowToleranceSecPerKm = 5.0,
            collapseWindows = 5,
            collapseMarginSecPerKm = 30.0,
            fastHintMarginSecPerKm = 15.0,
        )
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
    fun `범위 안 창 시간 합을 판정 창 시간 합으로 나눈다 빠른 창도 범위 안이다`() {
        val windows = List(22) { window(390.0) } + List(2) { window(330.0) } + window(450.0)

        val result = InRangeRatioCalculator.calculate(windows, range, raw)

        assertEquals(0.96, result.ratio!!, 1e-12)
        assertEquals(1_440_000L, result.inRangeMs)
        assertEquals(1_500_000L, result.judgedMs)
        // 빠른 창은 고칠 점용으로 따로 세지만 범위 안에도 들어간다.
        assertEquals(120_000L, result.fastOutMs)
        assertEquals(60_000L, result.slowOutMs)
        assertEquals(96, result.displayPercent)
    }

    @Test
    fun `범위 경계 fast·slow 페이스는 범위 안이다`() {
        val result = InRangeRatioCalculator.calculate(listOf(window(360.0), window(420.0)), range, raw)

        assertEquals(1.0, result.ratio)
    }

    @Test
    fun `창 시간으로 가중한다 마지막 짧은 창은 실제 길이만큼 센다`() {
        val windows = List(13) { window(390.0) } + window(390.0, seconds = 55) + List(6) { window(450.0) } + window(450.0, seconds = 5)

        val result = InRangeRatioCalculator.calculate(windows, range, raw)

        assertEquals(835_000L, result.inRangeMs)
        assertEquals(1_200_000L, result.judgedMs)
        assertEquals(0.6958, result.ratio!!, 1e-4)
        assertEquals(69, result.displayPercent)
    }

    @Test
    fun `GAP 거리가 있으면 GAP 페이스로 판정한다`() {
        // 원 페이스 450초는 느리지만 오르막이라 GAP 페이스는 390초다.
        val result = InRangeRatioCalculator.calculate(listOf(window(450.0, gapPace = 390.0), window(390.0, gapPace = 450.0)), range, raw)

        assertEquals(60_000L, result.inRangeMs)
        assertEquals(60_000L, result.slowOutMs)
        assertEquals(0.5, result.ratio)
    }

    @Test
    fun `거리를 알 수 없는 창은 분자 분모 모두에서 뺀다`() {
        val result = InRangeRatioCalculator.calculate(listOf(window(390.0), window(null), window(450.0)), range, raw)

        assertEquals(120_000L, result.judgedMs)
        assertEquals(0.5, result.ratio)
    }

    @Test
    fun `판정 창 시간이 0이면 비율은 null이다`() {
        val empty = InRangeRatioCalculator.calculate(emptyList(), range, raw)
        val noDistance = InRangeRatioCalculator.calculate(listOf(window(null)), range, raw)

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
        // 0~120초 390, 120~180초 일시정지(제자리), 180~240초 STOPPED_EXCLUDED(제자리), 240~300초 450, 300~310초 신호 불량, 310~370초 390.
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
        val pauses = listOf(ReportTracks.pause(start, 120, 180, PauseKind.MANUAL))
        val segments =
            listOf(
                ReportTracks.segment(0, start, TrackSegmentKind.STOPPED_EXCLUDED, 180, 240),
                ReportTracks.segment(1, start, TrackSegmentKind.SIGNAL_LOST, 300, 310),
            )

        val result = InRangeRatioCalculator.calculate(route, pauses, segments, gapDistances = null, targetPace = range, rules = raw)

        assertEquals(240_000L, result.judgedMs)
        assertEquals(180_000L, result.inRangeMs)
        assertEquals(60_000L, result.slowOutMs)
        assertEquals(0.75, result.ratio!!, 1e-9)
    }

    @Test
    fun `처음 3분은 판정에서 뺀다`() {
        // 처음 3분은 느리게 출발하고 이후 10분은 범위 안이다.
        val windows = List(3) { window(480.0) } + List(10) { window(390.0) }

        val result = InRangeRatioCalculator.calculate(windows, range, rules)

        assertEquals(600_000L, result.judgedMs)
        assertEquals(1.0, result.ratio)
    }

    @Test
    fun `짧은 목표 러닝도 출발 구간을 빼고 남은 시간만 판정한다`() {
        // 4분짜리 짧은 목표 러닝. 3분을 빼면 1분만 남는다(009 FR-001·FR-006, 2026-11-16).
        val windows = List(4) { window(390.0) }

        val result = InRangeRatioCalculator.calculate(windows, range, rules)

        assertEquals(60_000L, result.judgedMs)
    }

    @Test
    fun `출발 구간보다 짧은 러닝은 판정 시간이 0이라 비율이 없다`() {
        // 2분 42초 버티기처럼 3분 안에 끝난 러닝. 느리게 달렸어도 실패 비율로 잡히지 않는다(2026-11-16).
        val windows = List(2) { window(480.0) } + window(480.0, seconds = 42)

        val result = InRangeRatioCalculator.calculate(windows, range, rules)

        assertEquals(0L, result.judgedMs)
        assertNull(result.ratio)
        assertEquals(false, result.collapsed)
    }

    @Test
    fun `3분 이동 평균으로 세서 경계를 잠깐 넘은 1분 창은 범위 안으로 본다`() {
        // 1분 창 하나만 경계 + 15초로 튀었다. 앞뒤 창과 평균하면 경계 + 5초 안이다.
        val windows = List(3) { window(390.0) } + List(5) { window(415.0) } + window(435.0) + List(5) { window(415.0) }

        val raw = InRangeRatioCalculator.calculate(windows.drop(3), range, raw)
        val result = InRangeRatioCalculator.calculate(windows, range, rules)

        assertEquals(60_000L, raw.slowOutMs)
        assertEquals(0L, result.slowOutMs)
        assertEquals(1.0, result.ratio)
    }

    @Test
    fun `느린 쪽 경계에서 5초까지는 범위 안이다`() {
        val inside = List(3) { window(390.0) } + List(10) { window(425.0) }
        val outside = List(3) { window(390.0) } + List(10) { window(426.0) }

        assertEquals(1.0, InRangeRatioCalculator.calculate(inside, range, rules).ratio)
        assertEquals(0.0, InRangeRatioCalculator.calculate(outside, range, rules).ratio)
    }

    @Test
    fun `5분 이동 평균이 경계 + 30초보다 느려지면 비율과 상관없이 무너짐이다`() {
        // 앞 20분은 범위 안이고 마지막 5분만 경계 + 40초다. 비율은 80%로 기준을 넘는다.
        val windows = List(3) { window(390.0) } + List(20) { window(400.0) } + List(5) { window(460.0) }

        val result = InRangeRatioCalculator.calculate(windows, range, rules)

        assertEquals(true, result.collapsed)
        assertEquals(460.0, result.slowestPaceSecPerKm!!, 1e-9)
        assertEquals(true, result.ratio!! >= 0.70)
    }

    @Test
    fun `5분 이동 평균이 경계 + 30초 안이면 무너짐이 아니다`() {
        val windows = List(3) { window(390.0) } + List(20) { window(400.0) } + List(5) { window(450.0) }

        val result = InRangeRatioCalculator.calculate(windows, range, rules)

        assertEquals(false, result.collapsed)
        assertEquals(450.0, result.slowestPaceSecPerKm!!, 1e-9)
    }

    @Test
    fun `고칠 점용 빠른 시간은 5분 평균이 빠른 쪽 경계보다 15초 넘게 빠를 때만 센다`() {
        // 범위 360~420. 350초는 경계보다 10초 빠르고, 340초는 20초 빠르다.
        val slightlyFast = List(3) { window(390.0) } + List(10) { window(350.0) }
        val fast = List(3) { window(390.0) } + List(10) { window(340.0) }

        assertEquals(0L, InRangeRatioCalculator.calculate(slightlyFast, range, rules).fastOutMs)
        assertEquals(600_000L, InRangeRatioCalculator.calculate(fast, range, rules).fastOutMs)
        assertEquals(1.0, InRangeRatioCalculator.calculate(fast, range, rules).ratio)
    }
}
