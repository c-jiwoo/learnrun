package com.learnrun.feature.records

import com.learnrun.core.designsystem.chart.ChartRange

/** 날짜축 양옆 여유. 점이 하루뿐일 때 앞뒤로 이만큼만 보인다. */
internal const val SINGLE_DATE_PADDING_DAYS = 3L

/**
 * 날짜축 값(epochDay)이 모두 같으면 앞뒤 [padding]만큼의 범위를 준다. 값이 둘 이상이면 null로 두어 그래프가 스스로 정하게 한다.
 * 공용 chartRange는 값이 하나면 |값|의 5%를 더해 넓히는데, 날짜 값은 커서 축이 몇 년씩 벌어진다(S15P31E104-572).
 * 성장 그래프는 눈금에 실제 기록 날짜만 써서 축이 넓어도 없는 날짜를 보이지 않으므로 쓰지 않는다.
 */
internal fun singleDateRange(
    xs: List<Double>,
    padding: Double,
): ChartRange? {
    val only = xs.distinct().singleOrNull() ?: return null
    return ChartRange(only - padding, only + padding)
}
