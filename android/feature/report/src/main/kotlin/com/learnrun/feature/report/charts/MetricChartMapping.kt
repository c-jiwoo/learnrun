package com.learnrun.feature.report.charts

import com.learnrun.core.designsystem.chart.ChartBandColor
import com.learnrun.core.designsystem.chart.ChartRange
import com.learnrun.core.designsystem.chart.ChartXBand
import com.learnrun.core.designsystem.chart.ChartYBand
import com.learnrun.core.designsystem.chart.LineChartSeries
import com.learnrun.core.domain.report.chart.Band
import com.learnrun.core.domain.report.chart.BandKind
import com.learnrun.core.domain.report.chart.ChartData
import com.learnrun.core.domain.report.chart.Series
import java.time.Duration
import java.time.Instant
import com.learnrun.core.designsystem.chart.ChartPoint as LinePoint

// 009 ChartData(core:domain) → 011 LineChart 입력(core:designsystem). x는 시간축 시작부터의 초다.

/** 시간축 시작부터 [at]까지의 초. */
internal fun ChartData.secondsAt(at: Instant): Double = Duration.between(timeAxis.start, at).toMillis() / 1_000.0

internal fun ChartData.instantAt(seconds: Double): Instant = timeAxis.start.plusMillis((seconds * 1_000).toLong())

/** 시간축. 시작과 끝이 같으면(기록이 거의 없음) 1초로 넓힌다. */
internal fun ChartData.xRange(): ChartRange = ChartRange(0.0, maxOf(secondsAt(timeAxis.end), 1.0))

/**
 * 화면 점([Series.display])을 선 하나로 바꾼다. 값 없는 구간([Series.gaps])마다 그 가운데에 빈 점을 넣어 선을 끊는다.
 * 빈 구간을 가로질러 선을 잇지 않는다(FR-027 나중에 채우는 심박 구간 포함).
 */
internal fun ChartData.lineSeries(
    series: Series,
    label: String,
): LineChartSeries {
    val points = series.display.map { LinePoint(secondsAt(it.at), it.value) }
    val breaks =
        series.gaps.map { gap ->
            LinePoint((secondsAt(gap.start) + secondsAt(gap.end)) / 2, null)
        }
    return LineChartSeries(series.metric.name, label, (points + breaks).sortedBy { it.x })
}

/** 모든 차트에 같이 칠하는 시간 구간 띠. 목표 페이스 범위는 y 범위 띠라 [paceBands]로 따로 준다. */
internal fun ChartData.timeBands(): List<ChartXBand> =
    bands
        .filter { it.kind != BandKind.TARGET_RANGE }
        .map { ChartXBand(secondsAt(it.start), secondsAt(it.end), it.kind.bandColor()) }

/** 페이스 차트의 목표 페이스 범위 띠. */
internal fun ChartData.paceBands(): List<ChartYBand> =
    bands
        .filter { it.kind == BandKind.TARGET_RANGE }
        .mapNotNull { band -> band.valueRange?.let { ChartYBand(it.min, it.max, band.kind.bandColor()) } }

/** 범례에 보일 띠 종류. 기록에 있는 것만, [BandKind] 순서로. */
internal fun ChartData.legendKinds(): List<BandKind> = bands.map(Band::kind).distinct().sortedBy { it.ordinal }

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
