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
    val textPrimary: Color,
    val textStrong: Color,
    val textSecondary: Color,
    val textDisabled: Color,
    val onAccent: Color,
    val primary: LearnRunGradient,
    val primaryLip: Color,
    val primaryText: Color,
    val accentText: Color,
    val danger: LearnRunGradient,
    val dangerLip: Color,
    val cautionText: Color,
    val success: Color,
    val successText: Color,
    val warning: Color,
    val warningText: Color,
    val warningBackground: Color,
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
        textPrimary = Color(0xFF141A2E),
        textStrong = Color(0xFF3E4660),
        textSecondary = Color(0xFF56607A),
        textDisabled = Color(0xFF8A92A6),
        onAccent = Color(0xFFFFFFFF),
        primary = LearnRunGradient(Color(0xFF5C76FF), Color(0xFF7C4DFF)),
        primaryLip = Color(0xFF2F33B8),
        primaryText = Color(0xFF2E46D8),
        accentText = Color(0xFF5B2FD6),
        danger = LearnRunGradient(Color(0xFFFF7A68), Color(0xFFE5483A)),
        dangerLip = Color(0xFFA8281D),
        cautionText = Color(0xFFB8461A),
        success = Color(0xFF1DB97A),
        successText = Color(0xFF17714A),
        warning = Color(0xFFE0A21E),
        warningText = Color(0xFF8A4E0E),
        warningBackground = Color(0xFFFFF4E0),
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
    )

internal val LocalLearnRunColors = staticCompositionLocalOf { DioramaColors }
