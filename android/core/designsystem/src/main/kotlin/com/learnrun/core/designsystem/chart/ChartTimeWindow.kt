package com.learnrun.core.designsystem.chart

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** 전체 기록에서 공유하는 시간 창. 세로축과 원본 데이터에는 관여하지 않는다. */
@Stable
class ChartTimeWindow(
    val fullRange: ChartRange,
    initialMinutes: Int = 10,
    initialStart: Double = fullRange.min,
) {
    var minutes: Int by mutableStateOf(initialMinutes)
        private set
    var start: Double by mutableStateOf(initialStart.coerceIn(fullRange.min, fullRange.max - span))
        private set
    val span: Double get() = minOf(minutes * 60.0, fullRange.max - fullRange.min)
    val range: ChartRange get() = ChartRange(start, start + span)

    init {
        require(initialMinutes == 5 || initialMinutes == 10)
    }

    fun moveTo(value: Double) {
        if (value.isFinite()) start = value.coerceIn(fullRange.min, fullRange.max - span)
    }

    fun selectMinutes(value: Int) {
        require(value == 5 || value == 10)
        val center = start + span / 2
        minutes = value
        moveTo(center - span / 2)
    }
}
