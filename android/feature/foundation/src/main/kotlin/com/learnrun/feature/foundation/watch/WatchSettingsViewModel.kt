package com.learnrun.feature.foundation.watch

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * 설정 워치 항목이 쓰는 port. app이 013 `WatchPermissionCoordinator`를 감싸 넘긴다.
 * 워치 상태와 Health Connect 권한은 서로 바꾸지 않고 한 화면 상태로만 합친다.
 */
interface WatchSettingsController {
    fun observe(): Flow<WatchSettingsUiState>

    fun connect()

    suspend fun disconnect()

    /** 화면에 돌아올 때 워치 앱 상태와 Health Connect 권한을 다시 읽는다. */
    suspend fun refresh()
}

/** 연결·해제와 다시 읽기만 맡는다. 설치·권한 화면 이동은 OS 화면이라 Route가 app launcher에 넘긴다. */
class WatchSettingsViewModel(
    private val controller: WatchSettingsController,
) : ViewModel() {
    // 첫 상태를 읽기 전에는 null이다. 워치 없음으로 잠깐 보였다가 바뀌지 않게 화면을 그리지 않는다.
    val state: StateFlow<WatchSettingsUiState?> =
        controller.observe().stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    fun connect() = controller.connect()

    fun disconnect() {
        viewModelScope.launch { controller.disconnect() }
    }

    fun refresh() {
        viewModelScope.launch { controller.refresh() }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
