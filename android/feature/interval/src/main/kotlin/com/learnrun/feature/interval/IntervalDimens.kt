package com.learnrun.feature.interval

import androidx.compose.ui.unit.dp

/**
 * 007 화면 조각 간격·반경. 값은 DESIGN.md의 간격·반경 표에서 고른다.
 * core:designsystem에 간격 토큰이 생기면 그쪽으로 옮긴다.
 */
internal object IntervalDimens {
    // 화면 좌우 여백
    val screenPadding = 20.dp

    // 카드 안쪽
    val cardPadding = 16.dp

    // 요소 사이
    val itemGap = 8.dp

    // 큰 카드 반경
    val largeCardRadius = 28.dp

    // 작은 카드 반경
    val smallCardRadius = 22.dp
}
