package com.learnrun.feature.engagement.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.engagement.NotificationSettingsRepository
import com.learnrun.core.domain.engagement.ReminderScheduler
import com.learnrun.core.domain.engagement.RescheduleReason
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalTime
import javax.inject.Inject

/**
 * 알림 설정 화면 상태(T068). 저장된 값은 [NotificationSettingsRepository.observe]에서 받고, 바꿀 때마다 바로 저장한다.
 * 시간은 저장한 적이 없으면 07:00을 보이고, 요일 없이 저장해 profile 시간이 비어도 화면에서 고른 값을 둔다.
 */
@HiltViewModel
class NotificationSettingsViewModel
    @Inject
    constructor(
        private val repository: NotificationSettingsRepository,
        private val scheduler: ReminderScheduler,
    ) : ViewModel() {
        private val _state = MutableStateFlow(NotificationSettingsUiState.initial())
        val state: StateFlow<NotificationSettingsUiState> = _state.asStateFlow()

        init {
            viewModelScope.launch {
                repository.observe().collect { view ->
                    _state.update {
                        it.copy(
                            enabled = view.enabled,
                            time = view.time ?: it.time,
                            days = view.days,
                            nextAt = view.nextAt,
                            blockedReason = view.blockedReason,
                            exactAllowed = view.exactAlarmAllowed,
                            preview = view.preview,
                        )
                    }
                }
            }
        }

        /** 켤 수 있으면 true를 돌려준다. 화면은 true일 때 OS 알림 권한을 묻는다(API 33+). */
        fun setEnabled(enabled: Boolean): Boolean {
            val current = _state.value
            if (enabled && current.days.isEmpty()) {
                _state.update { it.copy(daysRequired = true) }
                return false
            }
            _state.update { it.copy(enabled = enabled, daysRequired = false) }
            save(enabled, current.time, current.days)
            return enabled
        }

        fun toggleDay(day: Int) {
            val current = _state.value
            val days = if (day in current.days) current.days - day else current.days + day
            if (current.enabled && days.isEmpty()) {
                _state.update { it.copy(daysRequired = true) }
                return
            }
            _state.update { it.copy(days = days, daysRequired = false) }
            save(current.enabled, current.time, days)
        }

        fun selectEveryDay() {
            val current = _state.value
            _state.update { it.copy(days = ALL_DAYS, daysRequired = false) }
            save(current.enabled, current.time, ALL_DAYS)
        }

        fun setTime(time: LocalTime) {
            val current = _state.value
            _state.update { it.copy(time = time) }
            // 꺼진 채 요일도 없으면 profile 시간이 비므로 저장하지 않고 화면에만 둔다.
            if (current.enabled || current.days.isNotEmpty()) save(current.enabled, time, current.days)
        }

        /** OS 설정에서 돌아오면 권한·정확한 알람 허용을 다시 읽어 예약과 안내를 맞춘다. */
        fun resume() {
            viewModelScope.launch { scheduler.reschedule(RescheduleReason.APP_FOREGROUND) }
        }

        private fun save(
            enabled: Boolean,
            time: LocalTime,
            days: Set<Int>,
        ) {
            viewModelScope.launch {
                val result = repository.save(enabled, time, days)
                _state.update { it.copy(saveFailed = result is DomainResult.Failure) }
            }
        }
    }
