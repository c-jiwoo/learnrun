package com.learnrun.feature.report.charts

import com.learnrun.core.designsystem.chart.ChartPoint
import com.learnrun.core.designsystem.chart.PaceFlowChartModel
import com.learnrun.core.domain.report.judge.PaceJudgementChart

/** 판정 그래프 도메인 값 → designsystem [PaceFlowChartModel]. 값은 그대로 옮기기만 한다. */
internal fun PaceJudgementChart.toFlowModel(): PaceFlowChartModel =
    PaceFlowChartModel(
        points = points.map { ChartPoint(it.minute, it.paceSecPerKm) },
        fastSecPerKm = fastSecPerKm,
        slowSecPerKm = slowSecPerKm,
        startExcludedUntilMinute = startExcludedUntilMinute,
        trend = trend?.let { PaceFlowChartModel.Trend(it.startMinute, it.startPaceSecPerKm, it.endMinute, it.endPaceSecPerKm) },
        smoothingMinutes = smoothingMinutes,
    )
