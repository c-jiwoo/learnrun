package com.learnrun.feature.prerun

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.prerun.PainArea
import com.learnrun.core.domain.prerun.model.PreRunState
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.feature.prerun.usecase.ObservePreRunState
import com.learnrun.feature.prerun.usecase.PreRunDraftSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * 시작 화면 ViewModel. feature 모듈에 Hilt를 두지 않으므로 app 모듈이 [entry]와 port로 직접 만든다.
 * 선택·체크인은 초안 세션으로 저장하고, 화면 이탈과 재진입 시 저장소의 보존·만료 규칙을 적용한다.
 */
class PreRunViewModel(
    entry: PreRunEntry,
    observe: ObservePreRunState,
    private val session: PreRunDraftSession? = null,
) : ViewModel() {
    private val selection = MutableStateFlow<RunSelection?>(null)
    private val initializing = MutableStateFlow(session != null)
    private val commandError = MutableStateFlow<DomainError?>(null)
    private val mutablePainNotice = MutableStateFlow(false)
    val painNotice = mutablePainNotice.asStateFlow()

    init {
        session?.let {
            viewModelScope.launch {
                record(it.open())
                initializing.value = false
            }
        }
    }

    // 첫 계획이 오기 전에는 화면 모드를 추측하지 않는다.
    // 무효가 된 선택은 그 값이 아직 남아 있을 때만 비운다. 그 사이 사용자가 새로 고른 값은 지우지 않는다.
    val state: StateFlow<PreRunState?> =
        combine(
            observe(entry, selection, session?.draft ?: flowOf(null)) { invalid ->
                selection.compareAndSet(invalid, null)
                session?.let { viewModelScope.launch { record(it.clearInvalidSelection(invalid)) } }
            },
            initializing,
            commandError,
        ) { value, loading, error -> if (loading) null else value.copy(error = error ?: value.error) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    fun onSelectionChange(next: RunSelection) {
        if (session == null) {
            selection.value = next
        } else {
            viewModelScope.launch { record(session.select(next)) }
        }
    }

    fun onPain(value: Boolean) = command { pain(value) }

    fun onFatigue(value: Int) = command { fatigue(value) }

    fun onPainArea(value: PainArea) = command { toggleArea(value) }

    fun dismissPainNotice() {
        mutablePainNotice.value = false
    }

    fun confirmCheckIn() {
        session?.let {
            viewModelScope.launch {
                when (val result = it.confirm()) {
                    is DomainResult.Failure -> {
                        commandError.value = result.error
                    }

                    is DomainResult.Success -> {
                        commandError.value = null
                        mutablePainNotice.value = result.value
                    }
                }
            }
        }
    }

    fun leave(onLeft: () -> Unit) {
        viewModelScope.launch {
            val result = session?.leave() ?: DomainResult.Success(Unit)
            record(result)
            if (result is DomainResult.Success) onLeft()
        }
    }

    fun resume() {
        session?.let {
            viewModelScope.launch {
                initializing.value = true
                record(it.open())
                initializing.value = false
            }
        }
    }

    fun stop() {
        session?.let {
            viewModelScope.launch {
                mutablePainNotice.value = false
                record(it.leave())
            }
        }
    }

    private fun command(action: suspend PreRunDraftSession.() -> DomainResult<Unit>) {
        session?.let { viewModelScope.launch { record(it.action()) } }
    }

    private fun record(result: DomainResult<Unit>) {
        commandError.value = (result as? DomainResult.Failure)?.error
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
