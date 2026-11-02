package com.learnrun.core.domain.report.chart

/** 전체 기록에서 보정한 선을 시간 창별로 다시 줄인다. raw·gaps는 원래 객체를 유지한다. */
object ChartWindowSeries {
    fun prepare(
        series: Series,
        breaks: List<TimeRange>,
    ): Series = series.copy(display = ChartDisplaySmoother.smooth(series.copy(display = series.raw), breaks))

    fun visible(
        series: Series,
        window: TimeRange,
        breaks: List<TimeRange>,
        maxPoints: Int = 600,
    ): Series {
        require(maxPoints >= 2)
        val points = series.display
        if (points.isEmpty()) return series

        fun lowerBound(at: java.time.Instant): Int {
            var low = 0
            var high = points.size
            while (low < high) {
                val mid = (low + high) ushr 1
                if (points[mid].at < at) low = mid + 1 else high = mid
            }
            return low
        }
        // 경계 양쪽의 두 점을 남겨 cubic 접선과 창 밖에서 들어오는 선을 유지한다.
        val first = (lowerBound(window.start) - 2).coerceAtLeast(0)
        val last = (lowerBound(window.end) + 3).coerceAtMost(points.size)
        val visible = points.subList(first, last)
        return series.copy(display = ChartSeriesBuilder.downsample(visible, breaks, maxPoints))
    }
}
