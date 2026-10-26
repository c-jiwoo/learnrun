package com.learnrun.core.domain.records

/** 한 사용자의 원본에서 저장된 localDate별 대표값을 날짜 오름차순으로 고른다. */
object DailyWeightSelector {
    // 같은 출처·측정 시각이면 UUID 문자열이 큰 기록을 골라 입력 순서에 영향을 받지 않게 한다.
    private val representativeOrder =
        compareBy<WeightRecord> { it.source == WeightRecordSource.MANUAL }
            .thenBy { it.measuredAt }
            .thenBy { it.id.toString() }

    fun select(records: List<WeightRecord>): List<DailyWeight> =
        records
            .groupBy { it.localDate }
            .toSortedMap()
            .map { (date, candidates) ->
                val representative = candidates.maxWith(representativeOrder)
                DailyWeight(
                    localDate = date,
                    weightKg = representative.weightKg,
                    source = representative.source,
                    recordId = representative.id,
                )
            }
}
