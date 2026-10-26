package com.learnrun.core.domain.records

import com.learnrun.core.domain.model.run.Split

/** 저장된 완료 기록의 수치만 집계한다. 기간과 계정 필터는 조회 계층이 맡는다. */
class SevenDaySummaryCalculator {
    data class Entry(
        val distanceMeters: Double?,
        val movingMs: Long?,
        val cadence: RunCadenceSummary? = null,
        val splits: List<Split> = emptyList(),
    )

    data class Summary(
        val runCount: Int,
        val avgDistanceMeters: Double?,
        val avgMovingMs: Double?,
        val aggregatePaceSecPerKm: Double?,
        val weightedCadenceSpm: Double?,
        val cadenceValidMs: Long,
        val splitPaces: List<SplitPaceAverage>,
    )

    fun calculate(entries: List<Entry>): Summary {
        val distances = entries.mapNotNull { it.distanceMeters?.takeIf { value -> value.isFinite() && value >= 0 } }
        val times = entries.mapNotNull { it.movingMs?.takeIf { value -> value >= 0 }?.toDouble() }
        val paired =
            entries.filter {
                it.distanceMeters != null && it.distanceMeters.isFinite() && it.distanceMeters > 0 &&
                    it.movingMs != null &&
                    it.movingMs > 0
            }
        val cadences = entries.mapNotNull { it.cadence }.filter { it.validMs > 0 && it.avgSpm.isFinite() && it.avgSpm >= 0 }
        val validMs = cadences.sumOf { it.validMs }
        val splits =
            entries.flatMap { it.splits }.filter {
                it.distanceMeters.isFinite() && it.distanceMeters >= 999.5 && it.movingMs > 0 &&
                    it.paceSecPerKm != null && it.paceSecPerKm.isFinite() && it.paceSecPerKm > 0
            }
        return Summary(
            entries.size,
            distances.averageOrNull(),
            times.averageOrNull(),
            pace(paired.sumOf { it.movingMs!!.toDouble() }, paired.sumOf { it.distanceMeters!! }),
            if (validMs > 0) cadences.sumOf { it.avgSpm * it.validMs } / validMs else null,
            validMs,
            splits.groupBy { it.index }.toSortedMap().map { (index, values) ->
                SplitPaceAverage(
                    index,
                    checkNotNull(pace(values.sumOf { it.movingMs.toDouble() }, values.sumOf { it.distanceMeters })),
                    values.size,
                )
            },
        )
    }

    private fun List<Double>.averageOrNull(): Double? = if (isEmpty()) null else average()

    private fun pace(
        movingMs: Double,
        meters: Double,
    ): Double? = if (meters > 0) movingMs / meters else null
}
