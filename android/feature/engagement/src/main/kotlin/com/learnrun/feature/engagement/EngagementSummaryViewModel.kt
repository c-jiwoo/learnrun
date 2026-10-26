package com.learnrun.feature.engagement

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.engagement.XpRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** 홈 상단·011 상단이 같이 읽는 012 요약 값(FR-005·FR-011). 두 화면이 같은 값을 보이도록 한 곳에서 만든다. */
@HiltViewModel
class EngagementSummaryViewModel
    @Inject
    constructor(
        xp: XpRepository,
    ) : ViewModel() {
        val totalXp: StateFlow<Int> = xp.observeTotal().stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), 0)

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
        }
    }
