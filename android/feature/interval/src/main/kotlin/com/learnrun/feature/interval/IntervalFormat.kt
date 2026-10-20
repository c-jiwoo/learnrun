package com.learnrun.feature.interval

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

/** 5분, 30초, 1분 30초. 1초 미만은 버린다. */
@Composable
internal fun durationText(ms: Long): String {
    val totalSeconds = (ms / 1_000).coerceAtLeast(0)
    val minutes = (totalSeconds / 60).toInt()
    val seconds = (totalSeconds % 60).toInt()
    return when {
        minutes == 0 -> stringResource(R.string.interval_seconds, seconds)
        seconds == 0 -> stringResource(R.string.interval_minutes, minutes)
        else -> stringResource(R.string.interval_minutes_seconds, minutes, seconds)
    }
}
