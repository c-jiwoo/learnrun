package com.learnrun.core.domain.report.chart

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.math.abs
import kotlin.math.sin

class ChartDisplaySmootherTest {
    private val start = Instant.parse("2026-10-30T00:00:00Z")

    private fun point(
        ms: Long,
        value: Double,
    ) = ChartPoint(start.plusMillis(ms), value)

    private fun series(
        points: List<ChartPoint>,
        display: List<ChartPoint> = points,
    ) = Series(Metric.PACE, display, points, emptyList())

    @Test
    fun `잔진동을 줄이되 원본과 커서 수치와 표본 시각은 보존한다`() {
        val raw = (0..120).map { point(it * 1_000L, 360.0 + if (it % 2 == 0) 10.0 else -10.0) }
        val source = series(raw)
        val display = ChartDisplaySmoother.smooth(source, emptyList())
        assertEquals(raw.map { it.at }, display.map { it.at })
        assertEquals(raw, source.raw)
        assertEquals(raw[60], source.valueAt(raw[60].at))
        val before = raw.zipWithNext().sumOf { (a, b) -> abs(b.value - a.value) }
        val after = display.zipWithNext().sumOf { (a, b) -> abs(b.value - a.value) }
        assertTrue(after < before * 0.1)
        assertTrue(display.all { it.value in 350.0..370.0 })
    }

    @Test
    fun `분 단위 변화의 봉우리 시각과 흐름은 유지한다`() {
        val raw = (0..120).map { point(it * 1_000L, 360.0 + 20.0 * sin(it * Math.PI / 120)) }
        val display = ChartDisplaySmoother.smooth(series(raw), emptyList())
        assertEquals(raw[60].at, display.maxBy { it.value }.at)
        // 4분 주기 봉우리는 페이스 보정(σ 15초)을 거쳐도 진폭의 90% 넘게 남는다.
        assertTrue(display[60].value > 378.0)
        assertTrue(display[30].value > display[10].value)
    }

    @Test
    fun `페이스는 30초 안쪽 GPS 흔들림을 걷어 내고 2분 주기 흐름은 남긴다`() {
        // 앞뒤 1분은 보정 창이 잘려 빼고 본다.
        val middle = start.plusSeconds(60)..start.plusSeconds(540)

        fun wave(periodSeconds: Int) = (0..600).map { point(it * 1_000L, 420.0 + 30.0 * sin(it * 2 * Math.PI / periodSeconds)) }
        val calm = ChartDisplaySmoother.smooth(series(wave(25)), emptyList()).filter { it.at in middle }
        assertTrue(calm.all { abs(it.value - 420.0) < 3.0 })
        val kept = ChartDisplaySmoother.smooth(series(wave(120)), emptyList()).filter { it.at in middle }
        assertTrue(kept.maxOf { it.value } - 420.0 > 30.0 * 0.6)
    }

    @Test
    fun `페이스 외 지표는 예전 보정 폭을 그대로 쓴다`() {
        val raw = (0..120).map { point(it * 1_000L, 170.0 + 10.0 * sin(it * 2 * Math.PI / 25)) }
        val pace = ChartDisplaySmoother.smooth(series(raw), emptyList())
        val cadence = ChartDisplaySmoother.smooth(Series(Metric.CADENCE, raw, raw, emptyList()), emptyList())
        val swing = { points: List<ChartPoint> -> points.subList(40, 80).let { p -> p.maxOf { it.value } - p.minOf { it.value } } }
        assertTrue(swing(cadence) > swing(pace) * 5)
    }

    @Test
    fun `측정 공백과 일시정지 양쪽 값은 섞지 않는다`() {
        val raw = (0..80).map { point(it * 1_000L, if (it < 40) 100.0 else 900.0) }
        val gap = TimeRange(start.plusSeconds(30), start.plusSeconds(50))
        val display = ChartDisplaySmoother.smooth(series(raw), listOf(gap))
        assertTrue(display.none { it.at > gap.start && it.at < gap.end })
        assertTrue(display.filter { it.at <= gap.start }.all { abs(it.value - 100.0) < 1e-9 })
        assertTrue(display.filter { it.at >= gap.end }.all { abs(it.value - 900.0) < 1e-9 })
    }

    @Test
    fun `불규칙하게 밀집한 표본에도 시간 가중치를 적용한다`() {
        val uniform = (0..60).map { point(it * 1_000L, 360.0 + sin(it / 12.0) * 10) }
        val dense =
            (0..600).mapNotNull {
                if (it % 10 == 0 || it in 250..350) point(it * 100L, 360.0 + sin(it / 120.0) * 10) else null
            }
        val target = listOf(point(30_000, 360.0))
        val a = ChartDisplaySmoother.smooth(series(uniform, target), emptyList()).single()
        val b = ChartDisplaySmoother.smooth(series(dense, target), emptyList()).single()
        assertEquals(a.value, b.value, 0.1)
    }

    @Test
    fun `두 시간 원본을 써도 표시 점 수는 늘지 않는다`() {
        val raw = (0 until 7_200).map { point(it * 1_000L, 360.0 + sin(it / 3.0)) }
        val targets = raw.filterIndexed { index, _ -> index % 12 == 0 }
        val display = ChartDisplaySmoother.smooth(series(raw, targets), emptyList())
        assertEquals(600, display.size)
        assertEquals(targets.map { it.at }, display.map { it.at })
    }

    @Test
    fun `빈 자료 한 점 두 점과 중복 시각을 안전하게 처리한다`() {
        assertTrue(ChartDisplaySmoother.smooth(series(emptyList()), emptyList()).isEmpty())
        val points = listOf(point(0, 360.0), point(1_000, 370.0))
        assertEquals(points, ChartDisplaySmoother.smooth(series(points), emptyList()))
        assertEquals(points.take(1), ChartDisplaySmoother.smooth(series(points.take(1)), emptyList()))
        val duplicates = List(50) { point(0, 360.0) } + point(1_000, 370.0) + point(2_000, 365.0)
        assertTrue(ChartDisplaySmoother.smooth(series(duplicates), emptyList()).all { it.value.isFinite() })
    }
}
