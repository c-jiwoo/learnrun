package com.learnrun.feature.records.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.learnrun.core.domain.assessment.PendingAssessment
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.records.RecordListItem
import com.learnrun.core.domain.records.RecordsReadRepository
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
import com.learnrun.feature.records.RecordsRewards
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn

data class RecordsEntry(
    val readiness: StageReadiness,
    val pending: PendingAssessment? = null,
    val canReassess: Boolean = false,
    val currentStageNumber: Int? = null,
)

data class RecordsListState(
    val entry: RecordsEntry? = null,
    val header: RecordsHeaderState = RecordsHeaderState(),
    val failed: Boolean = false,
)

/** 같은 PagingData를 상세 왕복·탭 재진입 때 다시 수집할 수 있도록 VM 범위에 보관한다. */
class RecordsListViewModel(
    records: RecordsReadRepository,
    entries: Flow<RecordsEntry>,
    weekly: Flow<WeeklyRunGuide?>,
    rewards: Flow<RecordsRewards?> = flowOf(null),
    accountId: Id,
) : ViewModel() {
    val pages: Flow<PagingData<RecordListItem>> = records.pagedList().cachedIn(viewModelScope)

    val state =
        combine(entries, weekly, rewards) { entry, guide, reward ->
            val ownGuide = guide?.takeIf { it.userId == accountId }
            RecordsListState(
                entry = entry,
                header = RecordsHeaderState(ownGuide?.completedRuns, ownGuide?.weeklyFrequency, reward?.takeIf { it.userId == accountId }),
            )
        }.catch { emit(RecordsListState(failed = true)) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RecordsListState())
}
