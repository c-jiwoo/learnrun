package com.learnrun.core.designsystem.chart

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsPropertyKey

enum class ChartMarker { CIRCLE, SQUARE, DIAMOND }

/** LearnRunTheme의 색만 사용하며 원본 지표나 출처의 의미는 호출자가 정한다. */
enum class ChartColor { PRIMARY, SECONDARY, POSITIVE, CAUTION }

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
)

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
)

/** 009가 커서 등을 얹을 때 쓰는 실제 plot 영역과 좌표 변환. 원점은 차트 왼쪽 위다. */
data class ChartPlot(
    val bounds: Rect,
    val xRange: ChartRange,
    val yRange: ChartRange,
) {
    fun position(
        x: Double,
        y: Double,
    ): Offset =
        Offset(
            bounds.left + ((x - xRange.min) / (xRange.max - xRange.min) * bounds.width).toFloat(),
            bounds.bottom - ((y - yRange.min) / (yRange.max - yRange.min) * bounds.height).toFloat(),
        )
}

object ChartSemantics {
    val PointCount = SemanticsPropertyKey<Int>("ChartPointCount")
    val SegmentCount = SemanticsPropertyKey<Int>("ChartSegmentCount")
    val BarCount = SemanticsPropertyKey<Int>("ChartBarCount")
    val PlotBounds = SemanticsPropertyKey<Rect>("ChartPlotBounds")
}
