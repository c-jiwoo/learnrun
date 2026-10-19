package com.learnrun.core.designsystem.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

internal val LearnRunTypography =
    Typography().run {
        copy(
            headlineLarge = headlineLarge.copy(fontWeight = FontWeight.Bold),
            headlineMedium = headlineMedium.copy(fontWeight = FontWeight.Bold),
            titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold),
            titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        )
    }

// 거리·시간·페이스처럼 달리는 중 숫자가 바뀌어도 폭이 흔들리지 않게 고정폭 숫자를 쓴다.
object LearnRunTextStyles {
    val metricLarge =
        TextStyle(
            fontSize = 48.sp,
            lineHeight = 56.sp,
            fontWeight = FontWeight.Bold,
            fontFeatureSettings = "tnum",
        )
    val metricMedium =
        TextStyle(
            fontSize = 28.sp,
            lineHeight = 36.sp,
            fontWeight = FontWeight.SemiBold,
            fontFeatureSettings = "tnum",
        )
}
