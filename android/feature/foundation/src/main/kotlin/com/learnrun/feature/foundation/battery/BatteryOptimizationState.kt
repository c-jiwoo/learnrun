package com.learnrun.feature.foundation.battery

import android.content.Context
import android.os.PowerManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect

/**
 * 런런이 배터리 최적화에서 빠져 있는지(OS 값). 휴대폰 설정에서 바꾸고 돌아올 수 있어 화면이 다시 보일 때마다 읽는다.
 * 읽을 수 없으면 null이다.
 */
@Composable
fun rememberBatteryOptimizationOff(): Boolean? {
    val context = LocalContext.current
    var off by remember(context) { mutableStateOf(readBatteryOptimizationOff(context)) }
    LifecycleResumeEffect(context) {
        off = readBatteryOptimizationOff(context)
        onPauseOrDispose {}
    }
    return off
}

internal fun readBatteryOptimizationOff(context: Context): Boolean? =
    context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName)
