package com.learnrun.feature.prerun

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.prerun.model.PreRunState
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.feature.prerun.usecase.ObservePreRunState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

/**
 * 시작 화면 ViewModel. feature 모듈에 Hilt를 두지 않으므로 app 모듈이 [entry]와 port로 직접 만든다.
 * 고른 종류·단계는 지금은 화면 안에서만 들고, draft 저장은 US1(T021)에서 붙인다.
 */
class PreRunViewModel(
    entry: PreRunEntry,
    observe: ObservePreRunState,
) : ViewModel() {
    private val selection = MutableStateFlow<RunSelection?>(null)

    // 첫 계획이 오기 전에는 화면 모드를 추측하지 않는다.
    // 무효가 된 선택은 그 값이 아직 남아 있을 때만 비운다. 그 사이 사용자가 새로 고른 값은 지우지 않는다.
    val state: StateFlow<PreRunState?> =
        observe(entry, selection) { invalid -> selection.compareAndSet(invalid, null) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    fun onSelectionChange(next: RunSelection) {
        selection.value = next
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
