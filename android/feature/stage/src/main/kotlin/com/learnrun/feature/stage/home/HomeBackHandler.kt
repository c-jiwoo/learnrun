package com.learnrun.feature.stage.home

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.OnBackPressedCallback
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * 홈 안에서 연 시트·안내·지도를 시스템 뒤로 가기로 닫는다. 이 모듈은 activity-compose 없이 activity만 쓰므로
 * 화면 뷰 트리의 뒤로 가기 디스패처에 직접 콜백을 건다. 나중에 건 콜백이 먼저 불린다.
 */
@Composable
internal fun HomeBackHandler(
    enabled: Boolean,
    onBack: () -> Unit,
) {
    val latest by rememberUpdatedState(onBack)
    val callback =
        remember {
            object : OnBackPressedCallback(enabled) {
                override fun handleOnBackPressed() = latest()
            }
        }
    SideEffect { callback.isEnabled = enabled }
    val view = LocalView.current
    val owner = LocalLifecycleOwner.current
    DisposableEffect(view, owner) {
        val dispatcher = (view.findViewTreeOnBackPressedDispatcherOwner() ?: view.context.dispatcherOwner())?.onBackPressedDispatcher
        dispatcher?.addCallback(owner, callback)
        onDispose { callback.remove() }
    }
}

private tailrec fun Context.dispatcherOwner(): OnBackPressedDispatcherOwner? =
    when (this) {
        is OnBackPressedDispatcherOwner -> this
        is ContextWrapper -> baseContext.dispatcherOwner()
        else -> null
    }
