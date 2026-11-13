package com.learnrun.core.designsystem.chart

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsPropertyKey

enum class ChartMarker { CIRCLE, SQUARE, DIAMOND }

/** LearnRunTheme의 색만 사용하며 원본 지표나 출처의 의미는 호출자가 정한다. */
enum class ChartColor { PRIMARY, SECONDARY, POSITIVE, CAUTION, NEUTRAL }

data class ChartPoint(
    val x: Double,
    val y: Double?,
    val label: String = "",
    val marker: ChartMarker = ChartMarker.CIRCLE,
) {
    init {
        require(x.isFinite())
        require(y == null || y.isFinite())
    }
}

/** key가 다른 계열은 연결하지 않는다. 예상값은 connectPoints=false로 전달한다. */
data class LineChartSeries(
    val key: String,
    val label: String,
    val points: List<ChartPoint>,
    val connectPoints: Boolean = true,
    val color: ChartColor = ChartColor.PRIMARY,
    val smooth: Boolean = false,
)

enum class ChartInterruptionKind { MISSING, PAUSED }

/** 원본 측정 범위에 대한 공백 위치. 화면 확대·이동이나 bridge 유무와 별개다. */
enum class ChartGapPosition { LEADING, TRAILING, INTERNAL }

/** 표시용 공백. bridge는 측정값이 아닌 연결선으로만 쓰고 커서 값에는 사용하지 않는다. */
data class ChartInterruption(
    val start: Double,
    val end: Double,
    val kind: ChartInterruptionKind,
    val bridgeStart: ChartPoint? = null,
    val bridgeEnd: ChartPoint? = null,
    val gapPosition: ChartGapPosition = ChartGapPosition.INTERNAL,
) {
    init {
        require(start.isFinite() && end.isFinite() && start < end)
    }

    /** 렌더러와 안내가 공유하는 조건. null y·동일 좌표에는 연결선을 만들지 않는다. */
    val canDrawBridge: Boolean
        get() =
            kind == ChartInterruptionKind.MISSING && bridgeStart?.y != null && bridgeEnd?.y != null &&
                (bridgeStart.x != bridgeEnd.x || bridgeStart.y != bridgeEnd.y)
}

data class BarChartItem(
    val label: String,
    val value: Double?,
    val color: ChartColor = ChartColor.PRIMARY,
) {
    init {
        require(value == null || value.isFinite())
    }
}

data class ChartRange(
    val min: Double,
    val max: Double,
) {
    init {
        require(min.isFinite() && max.isFinite() && min < max && (max - min).isFinite())
    }
}

data class ChartAxis(
    val range: ChartRange? = null,
    val formatter: (Double) -> String = { it.toString() },
    /** y축에서 작은 값을 위에 표시한다. 범위와 원본 값은 바꾸지 않는다. */
    val reversed: Boolean = false,
)

/** 009가 커서 등을 얹을 때 쓰는 실제 plot 영역과 좌표 변환. 원점은 차트 왼쪽 위다. */
data class ChartPlot(
    val bounds: Rect,
    val xRange: ChartRange,
    val yRange: ChartRange,
    val yReversed: Boolean = false,
) {
    fun position(
        x: Double,
        y: Double,
    ): Offset =
        Offset(
            bounds.left + ((x - xRange.min) / (xRange.max - xRange.min) * bounds.width).toFloat(),
            if (yReversed) {
                bounds.top + ((y - yRange.min) / (yRange.max - yRange.min) * bounds.height).toFloat()
            } else {
                bounds.bottom - ((y - yRange.min) / (yRange.max - yRange.min) * bounds.height).toFloat()
            },
        )
}

/**
 * 배경 띠 색. 값은 [ChartFrame]의 resolveBand가 LearnRunTheme 토큰으로 바꾼다(DESIGN.md 크기 절 차트 설명).
 * 띠가 겹쳐도 아래 띠가 보이도록 반투명으로 칠한다.
 */
enum class ChartBandColor { NEUTRAL, MUTED, TARGET, CAUTION, FATIGUE }

/** x 구간 배경 띠. [start]~[end]는 x축 값이다. */
data class ChartXBand(
    val start: Double,
    val end: Double,
    val color: ChartBandColor,
) {
    init {
        require(start.isFinite() && end.isFinite() && start <= end)
    }
}

/** y 범위 배경 띠. 목표 페이스 범위처럼 x 전체에 걸친다. */
data class ChartYBand(
    val min: Double,
    val max: Double,
    val color: ChartBandColor,
) {
    init {
        require(min.isFinite() && max.isFinite() && min <= max)
    }
}

object ChartSemantics {
    val YReversed = SemanticsPropertyKey<Boolean>("ChartYReversed")

    /** y축에 그린 글자. 범위 최소·가운데·최대 순서이고, 바로 앞과 같은 글자는 한 번만 둔다. */
    val YAxisLabels = SemanticsPropertyKey<List<String>>("ChartYAxisLabels")

    /**
     * x축 글자 후보. 선 차트 눈금은 바로 앞과 같은 글자를 한 번만 두고, 막대 차트는 막대마다 라벨을 둔다.
     * 좁은 차트에서 서로 겹치는 글자는 그릴 때 더 생략한다.
     */
    val XAxisLabels = SemanticsPropertyKey<List<String>>("ChartXAxisLabels")
    val PointCount = SemanticsPropertyKey<Int>("ChartPointCount")
    val SegmentCount = SemanticsPropertyKey<Int>("ChartSegmentCount")
    val BarCount = SemanticsPropertyKey<Int>("ChartBarCount")
    val PlotBounds = SemanticsPropertyKey<Rect>("ChartPlotBounds")
    val XBandCount = SemanticsPropertyKey<Int>("ChartXBandCount")
    val YBandCount = SemanticsPropertyKey<Int>("ChartYBandCount")
}
