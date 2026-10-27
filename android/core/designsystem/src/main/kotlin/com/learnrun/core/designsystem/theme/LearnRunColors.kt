package com.learnrun.core.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/** 왼쪽 위에서 오른쪽 아래로 잇는 키캡 면 색. 그라데이션을 못 쓰는 곳은 [mid]를 단색으로 쓴다. */
@Immutable
data class LearnRunGradient(
    val start: Color,
    val end: Color,
) {
    val mid: Color get() = Color((start.red + end.red) / 2f, (start.green + end.green) / 2f, (start.blue + end.blue) / 2f)

    fun brush(): Brush = Brush.linearGradient(listOf(start, end))
}

/** 아이콘 타일 하나의 면 그라데이션과 lip. */
@Immutable
data class IconTileColors(
    val face: LearnRunGradient,
    val lip: Color,
)

/** 페이스 상태 하나의 선·글자·배경 색. */
@Immutable
data class PaceColors(
    val line: Color,
    val text: Color,
    val background: Color,
)

/** DESIGN.md `색` 절의 토큰. 이름은 문서의 토큰 이름을 camelCase로 옮긴 것이다. */
@Immutable
data class LearnRunColors(
    val screen: Color,
    val surface: Color,
    val surfaceSunken: Color,
    val surfaceTint: Color,
    val field: Color,
    val cardLip: Color,
    val keyLip: Color,
    val line: Color,
    val keyDisabled: Color,
    val keyDisabledLip: Color,
    val scrim: Color,
    // 홈 단계 시트·잠긴 지형 안내처럼 섬 둘레만 밝히는 어둠막. 가장자리가 더 짙다.
    val scrimSpotlight: Color,
    val glass: Color,
    val glassLip: Color,
    val thumbLip: Color,
    val selectedSurface: Color,
    val selectedLip: Color,
    val controlBorder: Color,
    val focusLip: Color,
    val focusRing: Color,
    val progressDone: Color,
    val progressDoneLip: Color,
    val tileBlue: IconTileColors,
    val tileGreen: IconTileColors,
    val tileViolet: IconTileColors,
    val tileAmber: IconTileColors,
    val textPrimary: Color,
    val textStrong: Color,
    val textSecondary: Color,
    val textDisabled: Color,
    val onAccent: Color,
    val primary: LearnRunGradient,
    val primaryLip: Color,
    val primaryText: Color,
    val infoText: Color,
    val accentText: Color,
    val danger: LearnRunGradient,
    val dangerLip: Color,
    val destructive: LearnRunGradient,
    val destructiveLip: Color,
    val cautionText: Color,
    val success: Color,
    val successText: Color,
    val successBackground: Color,
    val successLip: Color,
    val warning: Color,
    val warningText: Color,
    val warningBackground: Color,
    val warningLip: Color,
    val inverseSurface: Color,
    val paceSlow: PaceColors,
    val paceInRange: PaceColors,
    val paceFast: PaceColors,
    val intervalFast: Color,
    val intervalEasy: Color,
    val intervalWarmup: Color,
    val gpsGood: Color,
    val gpsWeak: Color,
    val gpsLost: Color,
    val cautionBackground: Color,
    val cautionLip: Color,
    val cautionFill: Color,
    val cautionSurface: Color,
    val paused: Color,
    val intervalFastDone: Color,
    val intervalFastTodo: Color,
    val intervalEasyDone: Color,
    val intervalEasyTodo: Color,
    val intervalWarmupDone: Color,
    val intervalWarmupTodo: Color,
    val intervalCurrentTodo: Color,
    // 달리기 화면의 노란 안내 카드. 경고 배경보다 옅은 면에 진한 lip을 둔다.
    val noticeBackground: Color,
    val noticeLip: Color,
)

internal val DioramaColors =
    LearnRunColors(
        screen = Color(0xFFF7F8FF),
        surface = Color(0xFFFFFFFF),
        surfaceSunken = Color(0xFFEEF1F8),
        surfaceTint = Color(0xFFF1F4FF),
        field = Color(0xFFF4F6FB),
        cardLip = Color(0xFFDCE2F1),
        keyLip = Color(0xFFD5DCEF),
        line = Color(0x14141A2E),
        keyDisabled = Color(0xFFDDE2EE),
        keyDisabledLip = Color(0xFFC5CCDC),
        scrim = Color(0x6B141A2E),
        scrimSpotlight = Color(0x7A141A2E),
        glass = Color(0xD1FFFFFF),
        glassLip = Color(0xF2CDD6EC),
        thumbLip = Color(0x29141A2E),
        selectedSurface = Color(0xFFF5F3FF),
        selectedLip = Color(0xFF4B3FD0),
        controlBorder = Color(0xFFC9D0EA),
        focusLip = Color(0xFFC9C2FF),
        focusRing = Color(0x1A6C5CFF),
        progressDone = Color(0xFF9DB0FF),
        progressDoneLip = Color(0xFF7686E0),
        tileBlue = IconTileColors(LearnRunGradient(Color(0xFF6C8BFF), Color(0xFF3D5AFE)), lip = Color(0xFF2F33B8)),
        tileGreen = IconTileColors(LearnRunGradient(Color(0xFF4CC38A), Color(0xFF2F9E5B)), lip = Color(0xFF1F7A44)),
        tileViolet = IconTileColors(LearnRunGradient(Color(0xFFA07CFF), Color(0xFF7C4DFF)), lip = Color(0xFF5B2FD6)),
        tileAmber = IconTileColors(LearnRunGradient(Color(0xFFFFC65C), Color(0xFFE09A2B)), lip = Color(0xFFA9701A)),
        textPrimary = Color(0xFF141A2E),
        textStrong = Color(0xFF3E4660),
        textSecondary = Color(0xFF56607A),
        textDisabled = Color(0xFF8A92A6),
        onAccent = Color(0xFFFFFFFF),
        primary = LearnRunGradient(Color(0xFF5C76FF), Color(0xFF7C4DFF)),
        primaryLip = Color(0xFF2F33B8),
        primaryText = Color(0xFF2E46D8),
        infoText = Color(0xFF2E3A7A),
        accentText = Color(0xFF5B2FD6),
        danger = LearnRunGradient(Color(0xFFFF7A68), Color(0xFFE5483A)),
        dangerLip = Color(0xFFA8281D),
        destructive = LearnRunGradient(Color(0xFFE8693C), Color(0xFFC8461C)),
        destructiveLip = Color(0xFF8F2F12),
        cautionText = Color(0xFFB8461A),
        success = Color(0xFF1DB97A),
        successText = Color(0xFF17714A),
        successBackground = Color(0xFFEAF7EF),
        successLip = Color(0xFFC9EAD6),
        warning = Color(0xFFE0A21E),
        warningText = Color(0xFF8A4E0E),
        warningBackground = Color(0xFFFFF4E0),
        warningLip = Color(0xFFF3DDB4),
        inverseSurface = Color(0xFF141A2E),
        paceSlow = PaceColors(line = Color(0xFFE8892B), text = Color(0xFF9A5A12), background = Color(0xFFFBE6D2)),
        paceInRange = PaceColors(line = Color(0xFF3D5AFE), text = Color(0xFF2E46D8), background = Color(0xFFD9E0FF)),
        paceFast = PaceColors(line = Color(0xFFE0457A), text = Color(0xFFA8274F), background = Color(0xFFFBDCE7)),
        intervalFast = Color(0xFF7C4DFF),
        intervalEasy = Color(0xFF6F8CFF),
        intervalWarmup = Color(0xFF9AA6C4),
        gpsGood = Color(0xFF3D5AFE),
        gpsWeak = Color(0xFFE0A21E),
        gpsLost = Color(0xFF8A92A6),
        cautionBackground = Color(0xFFFFE3DB),
        cautionLip = Color(0xFFF2C4B8),
        cautionFill = Color(0x2EFF6B4A),
        cautionSurface = Color(0xFFFFF3EC),
        paused = Color(0xFFA3ACC2),
        intervalFastDone = Color(0xFF9C7BFF),
        intervalFastTodo = Color(0xFFDCD0FF),
        intervalEasyDone = Color(0xFF8CC377),
        intervalEasyTodo = Color(0xFFD3E9C6),
        intervalWarmupDone = Color(0xFFB5C2DE),
        intervalWarmupTodo = Color(0xFFDFE5F2),
        intervalCurrentTodo = Color(0xFFC9D2FF),
        noticeBackground = Color(0xFFFFF8EA),
        noticeLip = Color(0xFFF0D59D),
    )

internal val LocalLearnRunColors = staticCompositionLocalOf { DioramaColors }
