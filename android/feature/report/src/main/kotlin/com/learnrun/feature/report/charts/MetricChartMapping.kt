package com.learnrun.feature.report.charts

import com.learnrun.core.designsystem.chart.ChartBandColor
import com.learnrun.core.designsystem.chart.ChartGapPosition
import com.learnrun.core.designsystem.chart.ChartInterruption
import com.learnrun.core.designsystem.chart.ChartInterruptionKind
import com.learnrun.core.designsystem.chart.ChartRange
import com.learnrun.core.designsystem.chart.ChartXBand
import com.learnrun.core.designsystem.chart.LineChartSeries
import com.learnrun.core.domain.report.chart.Band
import com.learnrun.core.domain.report.chart.BandKind
import com.learnrun.core.domain.report.chart.ChartData
import com.learnrun.core.domain.report.chart.ChartDisplaySmoother
import com.learnrun.core.domain.report.chart.ChartSeriesBuilder
import com.learnrun.core.domain.report.chart.Series
import com.learnrun.core.domain.report.chart.TimeRange
import java.time.Duration
import java.time.Instant
import com.learnrun.core.designsystem.chart.ChartPoint as LinePoint

// 009 ChartData(core:domain) → 011 LineChart 입력(core:designsystem). x는 시간축 시작부터의 초다.

/** 시간축 시작부터 [at]까지의 초. */
internal fun ChartData.secondsAt(at: Instant): Double = Duration.between(timeAxis.start, at).toMillis() / 1_000.0

internal fun ChartData.instantAt(seconds: Double): Instant = timeAxis.start.plusMillis((seconds * 1_000).toLong())

/** 시간축. 시작과 끝이 같으면(기록이 거의 없음) 1초로 넓힌다. */
internal fun ChartData.xRange(): ChartRange = ChartRange(0.0, maxOf(secondsAt(timeAxis.end), 1.0))

/** 실제 기록과 가상 표본 모두 표시선만 보정한다. raw는 같은 객체를 유지해 커서 수치를 보존한다. */
internal fun ChartData.roundedSeries(series: Series): Series {
    val breaks = interruptions(series).map { TimeRange(instantAt(it.start), instantAt(it.end)) }
    return series.copy(display = ChartDisplaySmoother.smooth(series, breaks))
}

/** 측정 공백과 일시정지를 분리한다. 겹치는 구간에서는 일시정지를 우선한다. */
internal fun ChartData.interruptions(series: Series?): List<ChartInterruption> {
    val pauses = bands.filter { it.kind == BandKind.PAUSE }.map { TimeRange(it.start, it.end) }
    val gaps = series?.gaps.orEmpty().toMutableList()
    // 시작·끝에도 값이 없을 수 있다. 연결할 양 끝값이 없어도 원인은 표시한다.
    val raw = series?.raw.orEmpty()
    if (raw.isNotEmpty()) {
        if (Duration.between(timeAxis.start, raw.first().at).toMillis() > ChartSeriesBuilder.SAMPLE_GAP_MS) {
            gaps += TimeRange(timeAxis.start, raw.first().at)
        }
        if (Duration.between(raw.last().at, timeAxis.end).toMillis() > ChartSeriesBuilder.SAMPLE_GAP_MS) {
            gaps += TimeRange(raw.last().at, timeAxis.end)
        }
    }
    val boundaries =
        (gaps + pauses)
            .flatMap { listOf(it.start, it.end) }
            .map { it.coerceIn(timeAxis.start, timeAxis.end) }
            .distinct()
            .sorted()
    val ranges = mutableListOf<ChartInterruption>()
    boundaries.zipWithNext().forEach { (start, end) ->
        val kind =
            when {
                pauses.any { it.start < end && it.end > start } -> ChartInterruptionKind.PAUSED
                gaps.any { it.start < end && it.end > start } -> ChartInterruptionKind.MISSING
                else -> return@forEach
            }
        val next = ChartInterruption(secondsAt(start), secondsAt(end), kind)
        val last = ranges.lastOrNull()
        if (last?.kind == kind && last.end == next.start) {
            ranges[ranges.lastIndex] = last.copy(end = next.end)
        } else {
            ranges += next
        }
    }
    val points =
        series?.display.orEmpty().filter { point ->
            ranges.none { secondsAt(point.at) > it.start && secondsAt(point.at) < it.end }
        }
    return ranges.map { range ->
        if (range.kind == ChartInterruptionKind.PAUSED) return@map range
        val position =
            when {
                raw.isEmpty() -> ChartGapPosition.INTERNAL
                range.end <= secondsAt(raw.first().at) -> ChartGapPosition.LEADING
                range.start >= secondsAt(raw.last().at) -> ChartGapPosition.TRAILING
                else -> ChartGapPosition.INTERNAL
            }
        val missing = range.copy(gapPosition = position)
        val before = points.lastOrNull { secondsAt(it.at) <= range.start }
        val after = points.firstOrNull { secondsAt(it.at) >= range.end }
        val crossesPause = before != null && after != null && pauses.any { it.start < after.at && it.end > before.at }
        if (before == null || after == null || crossesPause) {
            missing
        } else {
            missing.copy(
                bridgeStart = LinePoint(secondsAt(before.at), before.value),
                bridgeEnd = LinePoint(secondsAt(after.at), after.value),
            )
        }
    }
}

/** 측정점과 표시용 점선은 분리하고, 공백 안의 점은 실선에서 제외한다. */
internal fun ChartData.lineSeries(
    series: Series,
    label: String,
    interruptions: List<ChartInterruption> = interruptions(series),
): LineChartSeries {
    val points =
        series.display
            .filter { point ->
                interruptions.none { secondsAt(point.at) > it.start && secondsAt(point.at) < it.end }
            }.map { LinePoint(secondsAt(it.at), it.value) }
    val breaks = interruptions.map { LinePoint((it.start + it.end) / 2, null) }
    return LineChartSeries(series.metric.name, label, (points + breaks).sortedBy { it.x }, smooth = true)
}

/** 사용자 요청으로 처음 1km·목표 범위 배경은 숨기고 실제 상태의 시간 구간 띠만 표시한다. */
internal fun ChartData.timeBands(): List<ChartXBand> =
    bands
        .filter { it.kind != BandKind.TARGET_RANGE && it.kind != BandKind.FIRST_KM }
        .map { ChartXBand(secondsAt(it.start), secondsAt(it.end), it.kind.bandColor()) }

/** 범례에 보일 띠 종류. 기록에 있는 것만, [BandKind] 순서로. */
internal fun ChartData.legendKinds(): List<BandKind> =
    bands
        .map(Band::kind)
        .filter {
            it != BandKind.TARGET_RANGE && it != BandKind.FIRST_KM
        }.distinct()
        .sortedBy { it.ordinal }

/** DESIGN.md 차트 띠 표. */
internal fun BandKind.bandColor(): ChartBandColor =
    when (this) {
        BandKind.TARGET_RANGE -> ChartBandColor.TARGET
        BandKind.FIRST_KM -> ChartBandColor.NEUTRAL
        BandKind.AFTER_FATIGUE -> ChartBandColor.FATIGUE
        BandKind.HEADWIND -> ChartBandColor.CAUTION
        BandKind.PAUSE -> ChartBandColor.MUTED
        BandKind.FAST -> ChartBandColor.INTERVAL_FAST
        BandKind.RECOVERY -> ChartBandColor.INTERVAL_EASY
    }
