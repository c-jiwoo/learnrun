package com.learnrun.core.domain.records

import java.time.LocalDate
import java.time.YearMonth

/**
 * 성장세의 페이스·케이던스 월별 흐름을 만든다. 달별 평균은 [SevenDaySummaryCalculator]로 구하고 여기서는 달로 묶기만 한다.
 * 페이스와 케이던스가 모두 없는 달은 건너뛰고, 남은 달이 2개 미만이면 비교할 게 없어 null을 돌려준다.
 */
class GrowthBodySignalsCalculator {
    data class Entry(
        val localDate: LocalDate,
        val run: SevenDaySummaryCalculator.Entry,
    )

    fun calculate(entries: List<Entry>): GrowthBodySignals? {
        val summary = SevenDaySummaryCalculator()
        val months =
            entries
                .groupBy { YearMonth.from(it.localDate) }
                .toSortedMap()
                .map { (month, values) ->
                    val result = summary.calculate(values.map { it.run })
                    GrowthMonthlyBody(month, result.aggregatePaceSecPerKm, result.weightedCadenceSpm)
                }.filter { it.paceSecPerKm != null || it.cadenceSpm != null }
        if (months.size < 2) return null
        return GrowthBodySignals(months.first(), months.last(), months.takeLast(MAX_MONTHS))
    }

    companion object {
        /** 선 그래프에 보이는 최대 달 수. 처음 달 비교([GrowthBodySignals.first])는 이 범위와 관계없이 가장 오래된 달이다. */
        const val MAX_MONTHS = 6
    }
}
