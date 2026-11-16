package com.learnrun.core.domain.records

import java.time.LocalDate

/** 저장된 날짜의 일별 대표값으로 지난주·이번 주 마지막 체중을 고른다. 비어 있는 주는 다른 주의 값으로 채우지 않는다. */
class WeeklyWeightComparisonRule {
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
        val state = if (current == null || previous == null) WeightComparisonState.INSUFFICIENT else WeightComparisonState.OK
        return WeeklyWeightComparison(current, previous, state)
    }
}
