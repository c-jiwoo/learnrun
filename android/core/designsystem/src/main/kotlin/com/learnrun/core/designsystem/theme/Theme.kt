package com.learnrun.core.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.format.TimeFormatter

/**
 * 앱 전체 테마. 디오라마 토큰([LearnRunTheme.colors] 등)을 내려 주고, Material 컴포넌트도 같은 색과 글꼴을 쓰게
 * MaterialTheme을 함께 맞춘다. 다크 모드 디자인은 아직 없어 어두운 모드에서는 Material 색만 임시 팔레트로 바뀐다.
 */
@Composable
fun LearnRunTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    timeFormatter: TimeFormatter = remember { TimeFormatter() },
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalTimeFormatter provides timeFormatter,
        LocalLearnRunColors provides DioramaColors,
        LocalLearnRunTypography provides DioramaTypography,
        LocalLearnRunDimens provides LearnRunDimens(),
        LocalLearnRunZones provides DioramaZones,
        LocalLearnRunMotion provides LearnRunMotion(),
        LocalLearnRunDistanceScene provides LearnRunDistanceScene(),
    ) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = MaterialTypography,
        ) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground, content = content)
        }
    }
}

/** 화면 코드는 hex 색이나 크기 숫자 대신 여기서 토큰을 꺼내 쓴다. */
object LearnRunTheme {
    val colors: LearnRunColors
        @Composable @ReadOnlyComposable
        get() = LocalLearnRunColors.current

    val typography: LearnRunTypography
        @Composable @ReadOnlyComposable
        get() = LocalLearnRunTypography.current

    val spacing: LearnRunSpacingScale
        @Composable @ReadOnlyComposable
        get() = LocalLearnRunDimens.current.spacing

    val shapes: LearnRunShapeScale
        @Composable @ReadOnlyComposable
        get() = LocalLearnRunDimens.current.shapes

    val sizes: LearnRunSizeScale
        @Composable @ReadOnlyComposable
        get() = LocalLearnRunDimens.current.sizes

    val elevation: LearnRunElevation
        @Composable @ReadOnlyComposable
        get() = LocalLearnRunDimens.current.elevation

    val zones: LearnRunZones
        @Composable @ReadOnlyComposable
        get() = LocalLearnRunZones.current

    val motion: LearnRunMotion
        @Composable @ReadOnlyComposable
        get() = LocalLearnRunMotion.current

    val distanceScene: LearnRunDistanceScene
        @Composable @ReadOnlyComposable
        get() = LocalLearnRunDistanceScene.current
}
