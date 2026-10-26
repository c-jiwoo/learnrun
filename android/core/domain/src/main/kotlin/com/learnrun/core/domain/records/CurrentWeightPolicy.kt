package com.learnrun.core.domain.records

/** 최신 저장 날짜의 대표 체중만 반환한다. 기록이 없으면 기본값 없이 null로 남긴다. */
object CurrentWeightPolicy {
    fun select(records: List<WeightRecord>): Double? = DailyWeightSelector.select(records).lastOrNull()?.weightKg
}
