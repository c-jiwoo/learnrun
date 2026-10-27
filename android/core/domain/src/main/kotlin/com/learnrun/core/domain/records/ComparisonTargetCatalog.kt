package com.learnrun.core.domain.records

object ComparisonTargetCatalog {
    @Suppress("ktlint:standard:property-naming")
    const val version = "draft-2026-10-19"

    val targets: List<ComparisonTarget> =
        listOf(
            ComparisonTarget("EIFFEL_TOWER", "에펠탑 높이", 330.0, ComparisonUnit.COUNT, ComparisonCategory.HEIGHT),
            ComparisonTarget("LOTTE_WORLD_TOWER", "롯데월드타워 높이", 560.0, ComparisonUnit.COUNT, ComparisonCategory.HEIGHT),
            ComparisonTarget("HALLASAN", "한라산 높이", 1_950.0, ComparisonUnit.COUNT, ComparisonCategory.HEIGHT),
            ComparisonTarget("EVEREST", "에베레스트 높이", 8_850.0, ComparisonUnit.COUNT, ComparisonCategory.HEIGHT),
            ComparisonTarget("HALF_MARATHON", "하프 마라톤", 21_100.0, ComparisonUnit.TIMES, ComparisonCategory.COURSE),
            ComparisonTarget("FULL_MARATHON", "마라톤 풀코스", 42_195.0, ComparisonUnit.TIMES, ComparisonCategory.COURSE),
            ComparisonTarget("SEOUL_DULLE_GIL", "서울 둘레길 한 바퀴", 157_000.0, ComparisonUnit.LAPS, ComparisonCategory.COURSE),
            ComparisonTarget("SEOUL_DAEJEON", "서울에서 대전까지", 140_000.0, ComparisonUnit.TIMES, ComparisonCategory.ROUTE),
            ComparisonTarget("SEOUL_BUSAN", "서울에서 부산까지", 400_000.0, ComparisonUnit.TIMES, ComparisonCategory.ROUTE),
            ComparisonTarget("HAN_RIVER", "한강 길이", 494_000.0, ComparisonUnit.TIMES, ComparisonCategory.ROUTE),
        )

    fun find(key: String): ComparisonTarget? = targets.find { it.key == key }
}
