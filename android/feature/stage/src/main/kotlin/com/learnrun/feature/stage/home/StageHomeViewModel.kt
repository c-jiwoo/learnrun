package com.learnrun.feature.stage.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.stage.TodayRunPlanReader
import com.learnrun.core.domain.stage.model.TodayRunPlan
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.retryWhen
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
            flow<TodayRunPlan?> { emitAll(reader.observe()) }
                .retryWhen { cause, _ ->
                    if (cause is CancellationException || cause !is Exception) throw cause
                    // 저장소 오류를 온보딩 상태로 바꾸지 않고, 이전 계정·단계도 화면에 남기지 않는다.
                    emit(null)
                    delay(1_000)
                    true
                }.stateIn(
                    viewModelScope,
                    SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000, replayExpirationMillis = 0),
                    null,
                )
    }
