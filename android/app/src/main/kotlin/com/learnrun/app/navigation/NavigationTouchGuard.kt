package com.learnrun.app.navigation

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.currentStateAsState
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
    val lifecycle = entry?.lifecycle
    val settled =
        if (lifecycle == null) {
            true
        } else {
            key(lifecycle) { lifecycle.currentStateAsState().value.isSettled() }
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

private fun Lifecycle.State.isSettled(): Boolean = isAtLeast(Lifecycle.State.RESUMED)

/**
 * 화면 전환이 끝났는지 지금 바로 읽는다. 맨 위 화면이 RESUMED이고, 전환 중이라 아직 남아 있는 화면(CREATED로 내려간 나가는 화면)이 없어야 한다.
 * navigate 직후에는 새 맨 위 화면이 STARTED라 걸러진다. 홈으로 돌아가는 pop은 홈이 바로 RESUMED가 되지만
 * 나가는 탭 화면이 [NavController.visibleEntries]에 CREATED로 남아 있어 걸러진다(S15P31E104-644).
 * 둘 다 navigate 안에서 바로 바뀌어 같은 프레임 안 두 번째 입력도 걸러진다. [currentBackStackEntryAsState]는 다음 프레임에야 바뀐다.
 */
internal fun NavController.isNavigationSettled(): Boolean {
    val top = currentBackStackEntry ?: return true
    return top.lifecycle.currentState.isSettled() &&
        visibleEntries.value.all { it.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) }
}

/**
 * 하단 탭 입력 문. 앞 화면 전환이 끝나기 전([isNavigationSettled]가 거짓) 탭은 버린다(S15P31E104-644).
 * 맨 위 화면이 어떤 이유로 RESUMED가 되지 않아도 탭이 굳지 않게, 기다리기 시작한 뒤 [MAX_BLOCK_MILLIS]가 지나면 다시 받는다.
 */
internal class TabTapGate(
    private val now: () -> Long = SystemClock::uptimeMillis,
) {
    private var waitingSince: Long? = null

    fun accept(settled: Boolean): Boolean {
        if (settled) {
            waitingSince = null
            return true
        }
        val time = now()
        val since = waitingSince ?: time.also { waitingSince = it }
        if (time - since < MAX_BLOCK_MILLIS) return false
        waitingSince = null
        return true
    }

    /** 탭으로 화면을 옮겼다. 이제부터 전환이 끝날 때까지 기다린다. */
    fun onNavigated() {
        waitingSince = now()
    }
}

internal const val MAX_BLOCK_MILLIS = 1_000L
