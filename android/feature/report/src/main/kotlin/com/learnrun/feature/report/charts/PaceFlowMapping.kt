package com.learnrun.feature.report.charts

import com.learnrun.core.designsystem.chart.ChartPoint
import com.learnrun.core.designsystem.chart.PaceFlowChartModel
import com.learnrun.core.domain.report.judge.PaceJudgementChart

/**
 * 판정 그래프 도메인 값 → designsystem [PaceFlowChartModel]. 값은 그대로 옮기기만 한다.
 * 1분 창 그대로 판정한 옛 규칙 기록은 5분 평균·유지 기준·후반 페이스 기준이 판정에 없었으므로 그리지 않는다.
 */
fun PaceJudgementChart.toFlowModel(): PaceFlowChartModel {
    val windowRules = smoothingMinutes > 1
    return PaceFlowChartModel(
        points = points.map { ChartPoint(it.minute, it.paceSecPerKm) },
        fastSecPerKm = fastSecPerKm,
        slowSecPerKm = slowSecPerKm,
        longPoints = if (windowRules) points.mapNotNull { p -> p.longPaceSecPerKm?.let { ChartPoint(p.minute, it) } } else emptyList(),
        keepLimitSecPerKm = slowLimitSecPerKm.takeIf { windowRules },
        collapseLimitSecPerKm = collapseLimitSecPerKm.takeIf { windowRules },
        smoothingMinutes = smoothingMinutes,
    )
}
