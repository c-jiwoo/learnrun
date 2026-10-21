package com.learnrun.feature.stage.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.stage.TodayRunPlanReader
import com.learnrun.core.domain.stage.model.TodayRunPlan
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class StageHomeViewModel
    @Inject
    constructor(
        reader: TodayRunPlanReader,
    ) : ViewModel() {
        // 첫 Room 방출 전에는 단계나 잠금 사유를 추측하지 않는다.
        val plan: StateFlow<TodayRunPlan?> =
            reader.observe().stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000, replayExpirationMillis = 0),
                null,
            )
    }
