package com.learnrun.core.domain.records

import java.math.BigDecimal
import java.time.LocalDate

/** 저장된 날짜의 일별 대표값을 비교한다. 비어 있는 주는 다른 주의 값으로 채우지 않는다. */
class WeightPaceNoticeRule {
    fun compare(
        points: List<DailyWeight>,
        weekStart: LocalDate,
    ): WeeklyWeightComparison {
        fun last(from: LocalDate) =
            points
                .filter { it.localDate >= from && it.localDate < from.plusWeeks(1) }
                .maxByOrNull { it.localDate }
                ?.weightKg
        val current = last(weekStart)
        val previous = last(weekStart.minusWeeks(1))
        if (current == null || previous == null) {
            return WeeklyWeightComparison(current, previous, null, WeightComparisonState.INSUFFICIENT)
        }
        val loss = BigDecimal.valueOf(previous).subtract(BigDecimal.valueOf(current))
        return WeeklyWeightComparison(
            current,
            previous,
            loss.toDouble(),
            if (loss > BigDecimal.ONE) WeightComparisonState.TOO_FAST else WeightComparisonState.OK,
        )
    }
}
