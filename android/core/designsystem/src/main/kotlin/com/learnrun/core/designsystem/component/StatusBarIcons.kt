package com.learnrun.core.designsystem.component

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.view.View
import android.view.Window
import android.view.WindowInsetsController
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView

/**
 * 상태 표시줄 아이콘(시계·배터리) 색을 화면 바탕에 맞춘다. 앱은 상태 표시줄을 투명하게 두고 화면 바탕을 그 뒤까지 그린다(S15P31E104-676).
 * 기본은 밝은 바탕용 어두운 아이콘이고, 우주 지형 하늘처럼 어두운 바탕이 상태 표시줄 뒤에 오면 [lightIcons]를 true로 넘긴다.
 * 이 화면이 빠지면 기본(어두운 아이콘)으로 되돌린다.
 */
@Composable
fun StatusBarIcons(lightIcons: Boolean) {
    if (LocalInspectionMode.current) return
    val view = LocalView.current
    val window = view.context.findActivity()?.window ?: return
    DisposableEffect(window, lightIcons) {
        window.setDarkStatusBarIcons(!lightIcons)
        onDispose { window.setDarkStatusBarIcons(true) }
    }
}

// designsystem 컴파일 classpath의 androidx.core가 낮아(WindowCompat.getInsetsController 없음) 플랫폼 API로 바꾼다.
private fun Window.setDarkStatusBarIcons(dark: Boolean) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val flag = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
        insetsController?.setSystemBarsAppearance(if (dark) flag else 0, flag)
    } else {
        @Suppress("DEPRECATION")
        decorView.systemUiVisibility =
            if (dark) {
                decorView.systemUiVisibility or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            } else {
                decorView.systemUiVisibility and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
            }
    }
}

private tailrec fun Context.findActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
