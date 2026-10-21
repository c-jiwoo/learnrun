package com.learnrun.core.designsystem.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// 다크 모드 디자인 전 임시 팔레트. 밝은 모드는 디오라마 토큰(DioramaColors)을 쓴다.
internal object LearnRunPalette {
    val Green10 = Color(0xFF00210F)
    val Green20 = Color(0xFF00391D)
    val Green30 = Color(0xFF00522C)
    val Green40 = Color(0xFF006D3B)
    val Green80 = Color(0xFF5FDD94)
    val Green90 = Color(0xFF7DFAAE)
    val Orange40 = Color(0xFF9C4400)
    val Orange80 = Color(0xFFFFB68C)
    val Orange90 = Color(0xFFFFDBC9)
    val Orange10 = Color(0xFF331200)
    val Red40 = Color(0xFFBA1A1A)
    val Red80 = Color(0xFFFFB4AB)
    val Red90 = Color(0xFFFFDAD6)
    val Red10 = Color(0xFF410002)
    val Neutral10 = Color(0xFF191C1A)
    val Neutral90 = Color(0xFFE1E3DF)
    val Neutral99 = Color(0xFFFBFDF8)
    val NeutralVariant30 = Color(0xFF414942)
    val NeutralVariant50 = Color(0xFF717971)
    val NeutralVariant80 = Color(0xFFC0C9BF)
    val NeutralVariant90 = Color(0xFFDCE5DB)
}

// Material 컴포넌트가 디오라마 토큰과 같은 색을 쓰도록 맞춘다.
internal val LightColors =
    with(DioramaColors) {
        lightColorScheme(
            primary = primaryText,
            onPrimary = onAccent,
            primaryContainer = surfaceTint,
            onPrimaryContainer = primaryText,
            secondary = accentText,
            onSecondary = onAccent,
            secondaryContainer = paceInRange.background,
            onSecondaryContainer = textPrimary,
            error = cautionText,
            onError = onAccent,
            errorContainer = warningBackground,
            onErrorContainer = cautionText,
            background = screen,
            onBackground = textPrimary,
            surface = surface,
            onSurface = textPrimary,
            surfaceVariant = surfaceSunken,
            onSurfaceVariant = textSecondary,
            outline = keyLip,
            inverseSurface = inverseSurface,
        )
    }

internal val DarkColors =
    with(LearnRunPalette) {
        darkColorScheme(
            primary = Green80,
            onPrimary = Green20,
            primaryContainer = Green30,
            onPrimaryContainer = Green90,
            secondary = Orange80,
            onSecondary = Orange10,
            secondaryContainer = Orange40,
            onSecondaryContainer = Orange90,
            error = Red80,
            onError = Red10,
            errorContainer = Red40,
            onErrorContainer = Red90,
            background = Neutral10,
            onBackground = Neutral90,
            surface = Neutral10,
            onSurface = Neutral90,
            surfaceVariant = NeutralVariant30,
            onSurfaceVariant = NeutralVariant80,
            outline = NeutralVariant50,
        )
    }
