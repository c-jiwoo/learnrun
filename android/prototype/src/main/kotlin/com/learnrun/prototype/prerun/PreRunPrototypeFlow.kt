package com.learnrun.prototype.prerun

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.prerun.model.GpsStatus
import com.learnrun.core.domain.prerun.model.RunModeLock
import kotlinx.coroutines.delay

private const val COUNTDOWN_STEP_MS = 1_000L

/**
 * 갤러리에서 시작 화면을 눌러 볼 수 있게 상태를 바꿔 주는 가짜 흐름. 실제 규칙은 005 ViewModel과 004·013이 정한다.
 * 시작을 누르면 카운트다운으로 넘어가고, 1에서 멈춘다(달리기 화면은 006 몫이라 여기서 띄우지 않는다).
 */
@Composable
internal fun PreRunStartPrototype(
    initial: PreRunStartUiState,
    onExit: () -> Unit,
) {
    var state by remember(initial) { mutableStateOf(initial) }
    var countdown by remember(initial) { mutableStateOf<PreRunCountdownUiState?>(null) }
    val current = countdown
    if (current != null) {
        BackHandler { countdown = null }
        LaunchedEffect(current.count) {
            if (current.count > 1) {
                delay(COUNTDOWN_STEP_MS)
                countdown = current.copy(count = current.count - 1)
            }
        }
        PreRunCountdownScreen(current, onCancel = { countdown = null })
        return
    }
    PreRunStartScreen(
        state = state,
        onAction = { action ->
            when (action) {
                PreRunStartAction.Back -> onExit()
                PreRunStartAction.Start -> countdown = PreRunCountdownUiState.from(state)
                else -> state = state.reduce(action)
            }
        },
    )
}

@Composable
internal fun PreRunCountdownPrototype(
    initial: PreRunCountdownUiState,
    onExit: () -> Unit,
    autoAdvance: Boolean,
) {
    var state by remember(initial) { mutableStateOf(initial) }
    if (autoAdvance) {
        LaunchedEffect(state.count) {
            delay(COUNTDOWN_STEP_MS)
            // 자동 진행은 3·2·1을 계속 돌려 보여 준다.
            state = state.copy(count = if (state.count > 1) state.count - 1 else PreRunCountdownUiState.START_COUNT)
        }
    }
    PreRunCountdownScreen(state, onCancel = onExit)
}

internal fun PreRunStartUiState.reduce(action: PreRunStartAction): PreRunStartUiState =
    when (action) {
        is PreRunStartAction.SelectKind -> {
            val interval = action.kind == RunKind.INTERVAL
            // FR-015: 인터벌이면 워치만을 잠그고, 워치만을 고른 상태였다면 다시 고르게 펼친다.
            val lock =
                when {
                    interval -> RunModeLock.INTERVAL_NEEDS_PHONE
                    modeLock == RunModeLock.INTERVAL_NEEDS_PHONE -> null
                    else -> modeLock
                }
            val mustRechoose = interval && runMode == RunMode.WATCH
            copy(
                kind = action.kind,
                modeLock = lock,
                runMode = if (mustRechoose) null else runMode,
                gps = if (mustRechoose) GpsStatus.SEARCHING else gps,
                methodExpanded = methodExpanded || mustRechoose,
            )
        }

        is PreRunStartAction.SelectPain -> {
            copy(pain = action.pain)
        }

        is PreRunStartAction.SelectFatigue -> {
            copy(fatigue = action.fatigue)
        }

        is PreRunStartAction.SelectMode -> {
            copy(
                runMode = action.mode,
                gps =
                    when {
                        action.mode == RunMode.WATCH -> GpsStatus.NOT_USED
                        gps == GpsStatus.NOT_USED -> GpsStatus.SEARCHING
                        else -> gps
                    },
            )
        }

        is PreRunStartAction.SelectPosition -> {
            copy(phonePosition = action.position)
        }

        is PreRunStartAction.SetAutoPause -> {
            copy(autoPause = action.enabled)
        }

        PreRunStartAction.ExpandMethod -> {
            copy(methodExpanded = true)
        }

        PreRunStartAction.Back, PreRunStartAction.Start -> {
            this
        }
    }
