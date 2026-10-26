package com.learnrun.feature.engagement

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.engagement.EvaluateReason
import com.learnrun.core.domain.engagement.NotificationSettingsRepository
import com.learnrun.core.domain.engagement.StreakRepository
import com.learnrun.core.domain.engagement.StreakSummary
import com.learnrun.core.domain.engagement.XpRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

/**
 * 홈 상단·011 상단·홈 목표 달성 카드가 같이 읽는 012 요약 값(FR-005·FR-011·FR-025). 두 화면이 같은 값을 보이도록 한 곳에서 만든다.
 * 화면이 열릴 때 판정을 한 번 다시 돌려 그 사이 바뀐 주를 반영한다(EvaluateReason.DATE_CHANGED).
 */
@HiltViewModel
class EngagementSummaryViewModel
    @Inject
    constructor(
        xp: XpRepository,
        private val streak: StreakRepository,
        notifications: NotificationSettingsRepository,
    ) : ViewModel() {
        val totalXp: StateFlow<Int> = xp.observeTotal().stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), 0)

        val streakSummary: StateFlow<StreakSummary?> =
            streak.observe().stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

        // 홈 목표 달성 카드의 "이번 주 달리기 알림은 쉬어요" 안내에 쓴다(FR-015·FR-025).
        val reminderEnabled: StateFlow<Boolean> =
            notifications.observe().map { it.enabled }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), false)

        init {
            viewModelScope.launch { streak.evaluateNow(EvaluateReason.DATE_CHANGED) }
        }

        fun onGoalCardShown(week: LocalDate) {
            viewModelScope.launch { streak.markGoalCardShown(week) }
        }

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
        }
    }
