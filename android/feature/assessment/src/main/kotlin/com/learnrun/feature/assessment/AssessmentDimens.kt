package com.learnrun.feature.assessment

import androidx.compose.ui.unit.dp

/**
 * 003 화면 간격·크기. 값은 DESIGN.md의 간격·크기 표에서 고른다.
 * core:designsystem에 간격 토큰이 생기면 그쪽으로 옮긴다.
 */
internal object AssessmentDimens {
    // 화면 좌우 여백
    val screenPadding = 20.dp

    // 섹션 사이
    val sectionGap = 12.dp

    // 카드 안쪽
    val cardPadding = 16.dp

    // 요소 사이
    val itemGap = 8.dp

    // 터치 영역·선택 옵션 최소 높이
    val minTouch = 48.dp

    // 주요 버튼 높이
    val primaryButtonHeight = 58.dp

    // 큰 카드 반경
    val largeCardRadius = 28.dp

    // 선택 옵션 반경
    val optionRadius = 16.dp
}
