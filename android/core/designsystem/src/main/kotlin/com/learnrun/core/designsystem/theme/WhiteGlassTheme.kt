package com.learnrun.core.designsystem.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.learnrun.core.designsystem.R
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** 기존 LearnRunTheme의 전역 팔레트는 유지하고 새 화면에 DESIGN.md를 적용한다. */
@Composable
fun WhiteGlassTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = WhiteGlassColors, typography = WhiteGlassTypography) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground, content = content)
    }
}

object WhiteGlassStyle {
    // 배경 블러를 사용하지 않는 표면은 문서의 85% 흰색 대체값을 쓴다.
    val glassFallback = Color.White.copy(alpha = 0.85f)
    val glassBorder = Color.White.copy(alpha = 0.85f)
    val transparent = Color.Transparent

    fun background(size: Size): Brush = gradient(size, 170.0, 0f to Color.White, 0.45f to Color(0xFFF4F6FF), 1f to Color(0xFFFBF4FF))

    fun primary(size: Size): Brush = gradient(size, 135.0, 0f to Color(0xFF3D5AFE), 1f to Color(0xFF7C4DFF))

    private fun gradient(
        size: Size,
        degrees: Double,
        vararg stops: Pair<Float, Color>,
    ): Brush {
        val radians = Math.toRadians(degrees)
        val direction = Offset(sin(radians).toFloat(), -cos(radians).toFloat())
        val halfLength = (abs(direction.x) * size.width + abs(direction.y) * size.height) / 2f
        val center = Offset(size.width / 2f, size.height / 2f)
        return Brush.linearGradient(*stops, start = center - direction * halfLength, end = center + direction * halfLength)
    }

    val targetNumber by lazy {
        TextStyle(
            fontFamily = Manrope,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 56.sp,
            lineHeight = 56.sp,
            letterSpacing = (-0.04).em,
        )
    }
}

private val WhiteGlassColors =
    lightColorScheme(
        primary = Color(0xFF2E46D8),
        onPrimary = Color.White,
        background = Color.White,
        onBackground = Color(0xFF141A2E),
        surface = WhiteGlassStyle.glassFallback,
        onSurface = Color(0xFF141A2E),
        onSurfaceVariant = Color(0xFF56607A),
    )

@OptIn(ExperimentalTextApi::class)
private fun notoFont(weight: FontWeight) =
    Font(
        resId = R.font.noto_sans_kr_variable,
        weight = weight,
        variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
    )

private val NotoSansKr = FontFamily(notoFont(FontWeight.Normal), notoFont(FontWeight.Medium), notoFont(FontWeight.Bold))

@OptIn(ExperimentalTextApi::class)
private val Manrope =
    FontFamily(
        Font(
            resId = R.font.manrope_variable,
            weight = FontWeight.ExtraBold,
            variationSettings = FontVariation.Settings(FontVariation.weight(800)),
        ),
    )

private val WhiteGlassTypography =
    Typography(
        headlineSmall = TextStyle(fontFamily = NotoSansKr, fontWeight = FontWeight.Bold, fontSize = 24.sp),
        titleLarge = TextStyle(fontFamily = NotoSansKr, fontWeight = FontWeight.Bold, fontSize = 18.sp),
        labelLarge = TextStyle(fontFamily = NotoSansKr, fontWeight = FontWeight.Bold, fontSize = 17.sp),
        labelMedium = TextStyle(fontFamily = NotoSansKr, fontWeight = FontWeight.Bold, fontSize = 13.sp),
        bodyLarge = TextStyle(fontFamily = NotoSansKr, fontWeight = FontWeight.Normal, fontSize = 15.sp),
        bodyMedium = TextStyle(fontFamily = NotoSansKr, fontWeight = FontWeight.Normal, fontSize = 14.sp),
        bodySmall = TextStyle(fontFamily = NotoSansKr, fontWeight = FontWeight.Normal, fontSize = 12.sp),
    )
