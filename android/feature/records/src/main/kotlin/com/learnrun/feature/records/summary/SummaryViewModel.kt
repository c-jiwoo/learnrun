package com.learnrun.feature.records.summary

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.records.RecordsReadRepository
import com.learnrun.core.domain.records.WeeklySummary
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class SummaryState(
    val summary: WeeklySummary? = null,
    val failed: Boolean = false,
)

class SummaryViewModel(
    records: RecordsReadRepository,
) : ViewModel() {
    val state =
        records
            .observeWeeklySummary()
            .map { SummaryState(it) }
            .catch { emit(SummaryState(failed = true)) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SummaryState())
}
