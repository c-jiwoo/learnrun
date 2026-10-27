package com.learnrun.feature.report.charts

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.report.chart.ChartSeriesBuilder
import com.learnrun.feature.report.navigation.ReportRoutes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * 지표 그래프 화면(T067). runId는 nav 인자(`ReportRoutes.RUN_ID`)로 받는다.
 * 기록을 Room에서 지켜보다가 바뀌면(013이 나중에 채운 심박 등) 그래프 데이터를 다시 만든다. 계산은 [ChartSeriesBuilder]가 한다.
 */
@HiltViewModel
class MetricDetailViewModel internal constructor(
    savedStateHandle: SavedStateHandle,
    observe: (RunId) -> Flow<RunRecord?>,
    dispatcher: CoroutineDispatcher,
) : ViewModel() {
    @Inject
    constructor(savedStateHandle: SavedStateHandle, runs: RunRepository) : this(savedStateHandle, runs::observe, Dispatchers.Default)

    private val runId: Id? =
        savedStateHandle.get<String>(ReportRoutes.RUN_ID)?.let { Id.parse(it, ReportRoutes.RUN_ID).getOrNull() }

    val uiState: StateFlow<MetricDetailUiState> =
        (runId?.let(observe) ?: flowOf(null))
            .map { run -> run?.let(::ready) ?: MetricDetailUiState.NotFound }
            .distinctUntilChanged()
            .flowOn(dispatcher)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), MetricDetailUiState.Loading)

    private fun ready(run: RunRecord): MetricDetailUiState =
        MetricDetailUiState.Ready(
            data = ChartSeriesBuilder.build(run),
            heartRateRecorded = run.tracking.heartRateSamples != null,
        )

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
