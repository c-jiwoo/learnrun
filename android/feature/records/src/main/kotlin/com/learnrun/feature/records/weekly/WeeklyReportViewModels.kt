package com.learnrun.feature.records.weekly

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.weeklyreport.WeeklyReport
import com.learnrun.core.domain.weeklyreport.WeeklyReportListItem
import com.learnrun.core.domain.weeklyreport.WeeklyReportRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

/** 목록 화면 상태. [items]가 null이면 아직 Room을 읽는 중이다. */
data class WeeklyReportListState(
    val items: List<WeeklyReportListItem>? = null,
)

/** 018 주간 리포트 목록(FR-028). 들어올 때 서버 변경분을 한 번 받는다. 화면은 Room 값만 그린다. */
class WeeklyReportListViewModel(
    private val reports: WeeklyReportRepository,
) : ViewModel() {
    val state: StateFlow<WeeklyReportListState> =
        reports
            .observeList()
            .map { WeeklyReportListState(it) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), WeeklyReportListState())

    init {
        viewModelScope.launch { reports.syncChanges() }
    }
}

/**
 * 상세 화면 상태.
 *
 * @property loaded Room을 한 번 읽었는지. 읽었는데 [report]가 null이면 단건 조회를 기다린다
 */
data class WeeklyReportDetailState(
    val report: WeeklyReport? = null,
    val loaded: Boolean = false,
)

/**
 * 018 주간 리포트 상세. 화면이 실제로 보이는 동안([setVisible]) 리포트가 있으면 처음 한 번만 읽음을 남기고(FR-028), Room에 아직 없으면(푸시로 연
 * 경우) 단건 조회를 한 번 한다. 뒤에 깔린 화면이나 백그라운드에서 만든 ViewModel은 읽음을 남기지 않는다.
 */
class WeeklyReportDetailViewModel(
    private val weekStart: LocalDate,
    private val reports: WeeklyReportRepository,
) : ViewModel() {
    private val mutableState = MutableStateFlow(WeeklyReportDetailState())
    val state: StateFlow<WeeklyReportDetailState> = mutableState.asStateFlow()
    private var marked = false
    private var refreshed = false
    private var visible = false

    init {
        viewModelScope.launch {
            reports.observe(weekStart).collect { report ->
                mutableState.value = WeeklyReportDetailState(report, loaded = true)
                if (report == null && !refreshed) {
                    refreshed = true
                    reports.refresh(weekStart)
                }
                markReadIfShown()
            }
        }
    }

    /** 화면 lifecycle이 STARTED 이상이면 true. Route가 부른다. */
    fun setVisible(value: Boolean) {
        visible = value
        if (value) viewModelScope.launch { markReadIfShown() }
    }

    private suspend fun markReadIfShown() {
        if (visible && state.value.report != null && !marked) {
            marked = true
            reports.markRead(weekStart)
        }
    }
}

private const val STOP_TIMEOUT_MS = 5_000L
