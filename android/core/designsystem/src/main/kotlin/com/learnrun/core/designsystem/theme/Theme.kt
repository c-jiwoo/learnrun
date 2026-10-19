package com.learnrun.core.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.format.TimeFormatter

@Composable
fun LearnRunTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    timeFormatter: TimeFormatter = remember { TimeFormatter() },
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalTimeFormatter provides timeFormatter) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = LearnRunTypography,
            content = content,
        )
    }
}
