package com.learnrun.feature.engagement.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.engagement.NotificationSettingsRepository
import com.learnrun.feature.engagement.settings.ALL_DAYS
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalTime
import javax.inject.Inject

/** 온보딩 알림 안내 입력값. 처음에는 꺼짐·요일 미선택·07:00이다(FR-020). */
data class RunReminderPromptUiState(
    val enabled: Boolean = false,
    val time: LocalTime = LocalTime.of(7, 0),
    val days: Set<Int> = emptySet(),
    val daysRequired: Boolean = false,
    val saving: Boolean = false,
    val saveFailed: Boolean = false,
)

/**
 * 002 온보딩 마지막 단계 알림 안내(T069, contracts/android-interfaces.md "002 연결 계약"). "다음"을 누를 때만 저장한다.
 * 꺼진 채 넘기거나 건너뛰면 아무것도 저장하지 않는다. 켜면 OS 권한을 한 번 묻고 결과와 관계없이 켜짐으로 저장한다(research R8).
 */
@HiltViewModel
class RunReminderPromptViewModel
    @Inject
    constructor(
        private val repository: NotificationSettingsRepository,
    ) : ViewModel() {
        private val _state = MutableStateFlow(RunReminderPromptUiState())
        val state: StateFlow<RunReminderPromptUiState> = _state.asStateFlow()

        fun setEnabled(enabled: Boolean) = _state.update { it.copy(enabled = enabled, daysRequired = false) }

        fun setTime(time: LocalTime) = _state.update { it.copy(time = time) }

        fun toggleDay(day: Int) {
            _state.update {
                val days = if (day in it.days) it.days - day else it.days + day
                it.copy(days = days, daysRequired = false)
            }
        }

        fun selectEveryDay() = _state.update { it.copy(days = ALL_DAYS, daysRequired = false) }

        fun next(
            requestNotificationPermission: ((Boolean) -> Unit) -> Unit,
            onDone: () -> Unit,
            onSkip: () -> Unit,
        ) {
            val current = _state.value
            if (current.saving) return
            if (!current.enabled) {
                onSkip()
                return
            }
            if (current.days.isEmpty()) {
                _state.update { it.copy(daysRequired = true) }
                return
            }
            _state.update { it.copy(saving = true, saveFailed = false) }
            requestNotificationPermission { _ ->
                viewModelScope.launch {
                    val result = repository.save(enabled = true, time = current.time, days = current.days)
                    _state.update { it.copy(saving = false, saveFailed = result is DomainResult.Failure) }
                    if (result is DomainResult.Success) onDone()
                }
            }
        }
    }
