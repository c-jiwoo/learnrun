package com.learnrun.feature.onboarding

import androidx.compose.ui.unit.dp

/**
 * 002 화면 간격·크기. 값은 DESIGN.md의 간격·반경·크기 표에서 고른다.
 * core:designsystem에 간격 토큰이 생기면 그쪽으로 옮긴다.
 */
internal object OnboardingDimens {
    // 화면 좌우 여백
    val screenPadding = 20.dp

    // 섹션 사이
    val sectionGap = 12.dp

    // 요소 사이
    val itemGap = 8.dp

    // 선택 옵션 안쪽
    val optionPadding = 16.dp

    // 선택 옵션 최소 높이(터치 영역)
    val optionMinHeight = 48.dp

    // 선택 옵션 반경
    val optionRadius = 16.dp

    // 선택된 옵션 테두리
    val selectedBorder = 2.dp

    // 주간 빈도 −/+ 버튼. DESIGN.md 주요 버튼 높이와 같다(터치 영역 48dp 이상).
    val stepperButton = 58.dp
}
