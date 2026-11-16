package com.learnrun.feature.engagement.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.engagement.NotificationSettingsRepository
import com.learnrun.core.domain.engagement.NotificationSettingsView
import com.learnrun.core.domain.engagement.ReminderScheduler
import com.learnrun.core.domain.engagement.RescheduleReason
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

        private data class SettingsChange(
            val enabled: Boolean,
            val time: LocalTime?,
            val days: Set<Int>,
        )

        // 마지막 요일을 해제해도 다음 활성화에 쓸 시간·요일 쌍은 유지한다.
        private var retainedDays: Set<Int> = emptySet()
        private var lastObserved: NotificationSettingsView? = null
        private var requested: SettingsChange? = null
        private val saveMutex = Mutex()

        init {
            viewModelScope.launch {
                repository.observe().collect { view ->
                    lastObserved = view
                    // 이전 저장의 관찰 값이 빠르게 연속해서 누른 최신 선택을 덮어쓰지 않게 한다.
                    if (requested?.let { it != SettingsChange(view.enabled, view.time, view.days) } == true) return@collect
                    // 켜는 중에는 설정 행만 먼저 바뀐 중간 관찰값을 화면에 내보내지 않는다.
                    if (_state.value.activationPending && requested != null) return@collect
                    applyObserved(view)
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
            if (current.enabled == enabled) return false
            _state.update { it.copy(enabled = enabled, daysRequired = false, activationPending = enabled && !current.enabled) }
            save(enabled, current.time, if (enabled) current.days else retainedDays)
            return enabled && !current.enabled
        }

        /** 꺼짐에서 켜짐으로 바뀔 때 true. 요일 선택도 스위치와 같은 권한 요청 경로를 쓴다. */
        fun toggleDay(day: Int): Boolean {
            val current = _state.value
            // 켜짐 화면이 준비되기 전 추가 요일 탭은 선택을 바꾸지 않는다.
            if (current.activationPending) return false
            // 꺼진 요일의 첫 탭은 기존 선택을 바꾸지 않고 알림만 켠다.
            if (!current.enabled && current.days.isNotEmpty()) return setEnabled(true)
            val days = if (day in current.days) current.days - day else current.days + day
            return selectDays(days)
        }

        fun selectEveryDay(): Boolean = if (_state.value.activationPending) false else selectDays(ALL_DAYS)

        private fun selectDays(days: Set<Int>): Boolean {
            val current = _state.value
            val enabled = days.isNotEmpty()
            _state.update {
                it.copy(
                    enabled = enabled,
                    days = if (enabled) days else retainedDays,
                    daysRequired = false,
                    activationPending = enabled && (!current.enabled || current.activationPending),
                )
            }
            save(enabled, current.time, if (enabled) days else retainedDays)
            return enabled && !current.enabled
        }

        fun setTime(time: LocalTime) {
            val current = _state.value
            _state.update { it.copy(time = time) }
            // 꺼진 채 요일도 없으면 profile 시간이 비므로 저장하지 않고 화면에만 둔다.
            val days = if (current.enabled) current.days else retainedDays
            if (days.isNotEmpty()) save(current.enabled, time, days)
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
            val change = SettingsChange(enabled, time.takeIf { days.isNotEmpty() }, days)
            requested = change
            retainedDays = days
            // 재예약 중에도 기존 안내를 유지해 카드가 사라졌다 나타나는 것을 막는다. 끌 때는 즉시 숨긴다.
            _state.update {
                it.copy(
                    saveFailed = false,
                    nextAt = if (enabled) it.nextAt else null,
                    preview = if (enabled) it.preview else null,
                )
            }
            viewModelScope.launch {
                saveMutex.withLock {
                    val result = repository.save(change.enabled, change.time, change.days)
                    if (requested === change) {
                        // save는 재예약까지 기다린다. 기존 수집기의 중간 값 대신 새 조회로 완성된 화면 정보를 읽는다.
                        val observed =
                            if (result is DomainResult.Success && _state.value.activationPending) {
                                repository.observe().first()
                            } else {
                                lastObserved
                            }
                        if (requested !== change) return@withLock
                        requested = null
                        if (result is DomainResult.Failure) {
                            if (observed != null) {
                                applyObserved(observed)
                            } else {
                                retainedDays = emptySet()
                                _state.value = NotificationSettingsUiState.initial()
                            }
                        } else if (observed != null &&
                            (_state.value.activationPending || change == SettingsChange(observed.enabled, observed.time, observed.days))
                        ) {
                            // 활성화 후 새 조회값은 정규화·외부 갱신으로 달라져도 최종 상태로 반영하고 대기를 끝낸다.
                            lastObserved = observed
                            applyObserved(observed)
                        }
                        _state.update { it.copy(saveFailed = result is DomainResult.Failure) }
                    }
                }
            }
        }

        private fun applyObserved(view: NotificationSettingsView) {
            retainedDays = view.days
            _state.update {
                it.copy(
                    enabled = view.enabled,
                    time = view.time ?: it.time,
                    days = view.days,
                    nextAt = view.nextAt,
                    blockedReason = view.blockedReason,
                    exactAllowed = view.exactAlarmAllowed,
                    preview = view.preview,
                    activationPending = false,
                )
            }
        }
    }
