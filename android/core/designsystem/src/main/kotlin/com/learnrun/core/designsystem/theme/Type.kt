package com.learnrun.core.designsystem.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Material 컴포넌트 글자도 디오라마 글꼴을 쓰게 한다. 화면 코드는 LearnRunTheme.typography를 쓴다.
internal val MaterialTypography =
    Typography().run {
        val body = TextStyle(fontFamily = NotoSansKrFamily)
        copy(
            displayLarge = displayLarge.merge(DioramaTypography.display),
            displayMedium = displayMedium.merge(DioramaTypography.display),
            displaySmall = displaySmall.merge(DioramaTypography.display),
            headlineLarge = headlineLarge.merge(DioramaTypography.display),
            headlineMedium = headlineMedium.merge(DioramaTypography.headline),
            headlineSmall = headlineSmall.merge(DioramaTypography.headline),
            titleLarge = titleLarge.merge(body).copy(fontWeight = FontWeight.Bold),
            titleMedium = titleMedium.merge(DioramaTypography.title),
            titleSmall = titleSmall.merge(body).copy(fontWeight = FontWeight.Bold),
            bodyLarge = bodyLarge.merge(DioramaTypography.body),
            bodyMedium = bodyMedium.merge(body),
            bodySmall = bodySmall.merge(DioramaTypography.caption),
            labelLarge = labelLarge.merge(DioramaTypography.label),
            labelMedium = labelMedium.merge(body).copy(fontWeight = FontWeight.Bold),
            labelSmall = labelSmall.merge(DioramaTypography.micro),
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
