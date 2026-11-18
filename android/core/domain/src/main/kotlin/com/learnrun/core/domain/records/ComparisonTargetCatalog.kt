package com.learnrun.core.domain.records

/**
 * 누적 거리 비교 대상. 기록 탭 누적 거리 장면의 아이콘 순서와 같다(가까운 것부터).
 * 2026-11-11에 마라톤·지역 출발 대상을 빼고 18개로 바꿨다(DEC-011-15). 서버 DistanceMilestoneService의 허용 목록과 버전이 같아야 한다.
 */
object ComparisonTargetCatalog {
    @Suppress("ktlint:standard:property-naming")
    const val version = "2026-11-11"

    val targets: List<ComparisonTarget> =
        listOf(
            ComparisonTarget("EIFFEL_TOWER", "에펠탑 높이", 330.0, ComparisonUnit.COUNT, ComparisonCategory.HEIGHT),
            ComparisonTarget("HALLASAN", "한라산 높이", 1_950.0, ComparisonUnit.COUNT, ComparisonCategory.HEIGHT),
            ComparisonTarget("EVEREST", "에베레스트 높이", 8_850.0, ComparisonUnit.COUNT, ComparisonCategory.HEIGHT),
            ComparisonTarget("MARIANA_TRENCH", "마리아나 해구 깊이", 10_994.0, ComparisonUnit.COUNT, ComparisonCategory.HEIGHT),
            ComparisonTarget("PANAMA_CANAL", "파나마 운하", 82_000.0, ComparisonUnit.TIMES, ComparisonCategory.ROUTE),
            ComparisonTarget("LONGEST_BRIDGE", "세계에서 가장 긴 다리", 164_800.0, ComparisonUnit.COUNT, ComparisonCategory.ROUTE),
            ComparisonTarget("JEJU_OLLE", "제주 올레길 완주", 437_000.0, ComparisonUnit.TIMES, ComparisonCategory.COURSE),
            ComparisonTarget("CAMINO_DE_SANTIAGO", "산티아고 순례길", 800_000.0, ComparisonUnit.TIMES, ComparisonCategory.COURSE),
            ComparisonTarget("SAHARA_CROSSING", "사하라 사막 횡단", 1_800_000.0, ComparisonUnit.TIMES, ComparisonCategory.ROUTE),
            ComparisonTarget("USA_CROSSING", "미국 대륙 횡단", 3_940_000.0, ComparisonUnit.TIMES, ComparisonCategory.ROUTE),
            ComparisonTarget("KOREA_COASTLINE", "대한민국 둘레", 4_544_000.0, ComparisonUnit.LAPS, ComparisonCategory.COURSE),
            ComparisonTarget("EARTH_CORE", "지구 중심까지", 6_371_000.0, ComparisonUnit.TIMES, ComparisonCategory.ROUTE),
            ComparisonTarget("GREAT_WALL", "만리장성", 8_852_000.0, ComparisonUnit.TIMES, ComparisonCategory.ROUTE),
            ComparisonTarget("TRANS_SIBERIAN", "시베리아 횡단 열차", 9_289_000.0, ComparisonUnit.TIMES, ComparisonCategory.ROUTE),
            ComparisonTarget("POLE_TO_POLE", "북극에서 남극까지", 20_004_000.0, ComparisonUnit.TIMES, ComparisonCategory.ROUTE),
            ComparisonTarget("GEO_SATELLITE", "천리안 위성 높이", 35_786_000.0, ComparisonUnit.COUNT, ComparisonCategory.HEIGHT),
            ComparisonTarget("EARTH_LAP", "지구 한 바퀴", 40_075_000.0, ComparisonUnit.LAPS, ComparisonCategory.COURSE),
            ComparisonTarget("MOON", "달까지 거리", 384_400_000.0, ComparisonUnit.TIMES, ComparisonCategory.ROUTE),
        )

    fun find(key: String): ComparisonTarget? = targets.find { it.key == key }
}
