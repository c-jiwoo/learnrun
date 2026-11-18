package com.learnrun.feature.foundation.battery

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/** [BatterySettingsTarget]을 OS 설정 화면으로 여는 UI adapter. 테스트는 가짜 구현을 넣는다. */
fun interface BatterySettingsLauncher {
    /** 설정 화면을 하나라도 열었으면 true. */
    fun launch(target: BatterySettingsTarget): Boolean
}

@Composable
fun rememberBatterySettingsLauncher(): BatterySettingsLauncher {
    val context = LocalContext.current
    return remember(context) { BatterySettingsLauncher { openSettings(context, it) } }
}

/**
 * 앞에서부터 열 수 있는 화면을 연다. 제조사 ROM이 화면을 빼 둔 경우를 위해 최적화 목록·설정 첫 화면을 뒤에 둔다.
 * 배터리 최적화는 런런 앱 정보부터 연다. 최적화 목록은 전체 앱이 나와 사용자가 런런을 직접 찾아야 하고, 앱 정보에서는
 * 배터리 > '제한 없음'만 고르면 된다(안내 단계와 같은 길, S15P31E104-601).
 * 직접 제외 요청(ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)은 Play 정책 확인 전이라 쓰지 않는다(research 9절).
 */
internal fun settingsActions(target: BatterySettingsTarget): List<String> =
    when (target) {
        BatterySettingsTarget.BATTERY_OPTIMIZATION -> {
            listOf(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS,
                Settings.ACTION_SETTINGS,
            )
        }

        BatterySettingsTarget.APP_DETAILS -> {
            listOf(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Settings.ACTION_SETTINGS)
        }
    }

internal fun openSettings(
    context: Context,
    target: BatterySettingsTarget,
): Boolean {
    for (action in settingsActions(target)) {
        val intent = Intent(action)
        if (action == Settings.ACTION_APPLICATION_DETAILS_SETTINGS) intent.data = Uri.fromParts("package", context.packageName, null)
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
            return true
        } catch (_: ActivityNotFoundException) {
            // 다음 화면으로 넘어간다.
        } catch (_: SecurityException) {
            // 일부 제조사 ROM은 설정 화면을 막아 두고 SecurityException을 던진다.
        }
    }
    return false
}
