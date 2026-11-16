package com.learnrun.app.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavController
import androidx.navigation.compose.currentBackStackEntryAsState
import kotlinx.coroutines.delay

/**
 * 화면이 바뀌는 동안 NavHost 안 터치를 막는다. 새 화면은 전환 애니메이션이 끝나야 RESUMED가 되는데, 그 사이에도 사라지는
 * 화면의 버튼이 터치를 받아 같은 화면으로 navigate가 여러 번 불리면 같은 화면이 여러 겹 쌓였다(S15P31E104-617).
 * 버튼마다 막지 않고 여기서 한 번에 막아 기능 모듈 안 이동·저장 뒤 닫기 연타까지 같이 막는다.
 * 맨 위 화면이 어떤 이유로 RESUMED가 되지 않아도 화면이 굳지 않게 [MAX_BLOCK_MILLIS]가 지나면 다시 받는다.
 */
@Composable
internal fun Modifier.blockTouchesWhileNavigating(navController: NavController): Modifier {
    val entry by navController.currentBackStackEntryAsState()
    val settled by produceState(entry?.lifecycle?.currentState.isSettled(), entry) {
        val lifecycle = entry?.lifecycle
        if (lifecycle == null) {
            value = true
        } else {
            lifecycle.currentStateFlow.collect { value = it.isSettled() }
        }
    }
    var timedOut by remember(entry) { mutableStateOf(false) }
    LaunchedEffect(entry, settled) {
        if (!settled) {
            delay(MAX_BLOCK_MILLIS)
            timedOut = true
        }
    }
    val blocking = !settled && !timedOut
    return pointerInput(blocking) {
        if (!blocking) return@pointerInput
        awaitPointerEventScope {
            while (true) {
                // 자식보다 먼저(Initial) 받아 소비하면 clickable·스크롤이 이 누름을 무시한다.
                awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
            }
        }
    }
}

private fun Lifecycle.State?.isSettled(): Boolean = this == null || isAtLeast(Lifecycle.State.RESUMED)

internal const val MAX_BLOCK_MILLIS = 1_000L
