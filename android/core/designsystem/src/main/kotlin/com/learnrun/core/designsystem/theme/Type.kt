package com.learnrun.core.designsystem.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Material 컴포넌트 글자도 디오라마 글자 역할을 그대로 쓰게 한다. Material 이름마다 크기가 큰 것부터 작은 것 순서로 같은 역할의
 * 토큰을 연결한다. 화면 코드는 LearnRunTheme.typography를 쓴다.
 */
internal val MaterialTypography =
    Typography().run {
        val t = DioramaTypography
        copy(
            displayLarge = displayLarge.merge(t.display),
            displayMedium = displayMedium.merge(t.display),
            displaySmall = displaySmall.merge(t.display),
            headlineLarge = headlineLarge.merge(t.headlineLarge),
            headlineMedium = headlineMedium.merge(t.headline),
            headlineSmall = headlineSmall.merge(t.headlineSmall),
            titleLarge = titleLarge.merge(t.headlineSmall),
            titleMedium = titleMedium.merge(t.title),
            titleSmall = titleSmall.merge(t.label),
            bodyLarge = bodyLarge.merge(t.body),
            bodyMedium = bodyMedium.merge(t.bodySmall),
            bodySmall = bodySmall.merge(t.caption),
            labelLarge = labelLarge.merge(t.label),
            labelMedium = labelMedium.merge(t.labelSmall),
            labelSmall = labelSmall.merge(t.micro),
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
