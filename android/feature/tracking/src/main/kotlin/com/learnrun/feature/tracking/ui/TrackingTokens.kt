package com.learnrun.feature.tracking.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 달리기 화면 시각 토큰. 값은 레포 루트 DESIGN.md(초안 2026-10-20)를 그대로 옮긴다. 화면 코드는 이 값만 쓴다.
 * DESIGN.md가 바뀌면 여기만 고친다.
 */
internal object TrackingTokens {
    // 간격(DESIGN.md 간격)
    val screenPadding = 20.dp
    val sectionGap = 12.dp
    val itemGap = 8.dp
    val cardPadding = 16.dp

    // 반경·크기(DESIGN.md 반경·크기)
    val smallCardRadius = 22.dp
    val minTouch = 48.dp
    val primaryButtonHeight = 58.dp

    // 진행 링 두께·게이지 높이는 DESIGN.md 간격 스케일(4·6·8·…·14) 값을 쓴다.
    val finishRingStroke = 6.dp
    val gaugeHeight = 14.dp

    // 글자 크기(DESIGN.md 글자 크기). 남은 값은 타이머 대형 숫자, 거리는 목표 숫자, 보조 지표는 카드 제목 크기다.
    val timerSize = 72.sp
    val goalSize = 56.sp
    val metricSize = 18.sp
    val labelSize = 13.sp
    val captionSize = 12.sp

    // 색(DESIGN.md 색·페이스 게이지 전용 색)
    val textPrimary = Color(0xFF141A2E)
    val textSecondary = Color(0xFF56607A)
    val primaryStart = Color(0xFF3D5AFE)
    val primaryEnd = Color(0xFF7C4DFF)
    val primaryText = Color(0xFF2E46D8)
    val success = Color(0xFF1DB97A)
    val cautionText = Color(0xFFB8461A)
    val cautionBg = Color(0x1FE0561E)
    val cautionAccent = Color(0xFFE0561E)
    val glass = Color(0x94FFFFFF)
    val slow = Color(0xFFE8892B)
    val slowText = Color(0xFF9A5A12)
    val fast = Color(0xFFE0457A)
    val fastText = Color(0xFFA8274F)

    // 종료 길게 누르기(research 17절 초안 1.5초).
    const val FINISH_HOLD_MS = 1_500
}
