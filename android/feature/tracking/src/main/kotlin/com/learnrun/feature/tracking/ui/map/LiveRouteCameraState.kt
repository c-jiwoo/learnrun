package com.learnrun.feature.tracking.ui.map

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.learnrun.core.designsystem.component.LiveRouteCameraMode
import com.learnrun.core.designsystem.component.LiveRouteFreeView

/**
 * 펼친 지도 카메라(017 data-model 3절). 화면 상태로만 들고 ViewModel에는 두지 않는다.
 * 펼치면 전체 맞춤, 손으로 움직이면 직접 움직임, "내 위치"를 누르면 따라가기다. 작은 지도는 늘 따라가기라 이 holder를 쓰지 않는다.
 * 화면을 껐다 켜도 모드는 그대로다. 손으로 옮긴 화면(좌표)은 저장하지 않고, 다시 만들어지면 전체 맞춤으로 돌아간다.
 */
@Stable
class LiveRouteCameraState(
    initial: LiveRouteCameraMode = LiveRouteCameraMode.FIT_ALL,
) {
    var mode by mutableStateOf(initial)
        private set

    var freeView by mutableStateOf(LiveRouteFreeView.NONE)
        private set

    /** "내 위치"를 누른 직후. 정확도 원을 잠깐 넓게 그린다. 실제 정확도 값은 바꾸지 않는다. */
    var locating by mutableStateOf(false)
        private set

    /** 손으로 끌거나 확대했다. 새 위치가 와도 사용자가 고른 화면을 옮기지 않는다. */
    fun onUserMove(view: LiveRouteFreeView = freeView) {
        mode = LiveRouteCameraMode.FREE
        freeView = view
        locating = false
    }

    /** "내 위치". 지금 위치를 가운데에 두고 다시 따라간다. */
    fun locate() {
        mode = LiveRouteCameraMode.FOLLOW
        freeView = LiveRouteFreeView.NONE
        locating = true
    }

    fun locateShown() {
        locating = false
    }

    /** 다시 펼쳤다. 달린 길 전체를 맞춘다. */
    fun fitAll() {
        mode = LiveRouteCameraMode.FIT_ALL
        freeView = LiveRouteFreeView.NONE
        locating = false
    }

    companion object {
        val Saver: Saver<LiveRouteCameraState, String> =
            Saver(
                save = { if (it.mode == LiveRouteCameraMode.FREE) LiveRouteCameraMode.FIT_ALL.name else it.mode.name },
                restore = { LiveRouteCameraState(LiveRouteCameraMode.valueOf(it)) },
            )
    }
}

@Composable
fun rememberLiveRouteCameraState(): LiveRouteCameraState = rememberSaveable(saver = LiveRouteCameraState.Saver) { LiveRouteCameraState() }
