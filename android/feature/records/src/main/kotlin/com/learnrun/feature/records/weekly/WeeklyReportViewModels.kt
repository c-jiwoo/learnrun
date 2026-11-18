package com.learnrun.feature.records.weekly

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.weeklyreport.WeeklyReport
import com.learnrun.core.domain.weeklyreport.WeeklyReportListItem
import com.learnrun.core.domain.weeklyreport.WeeklyReportRefresh
import com.learnrun.core.domain.weeklyreport.WeeklyReportRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * 목록 화면 상태. [items]가 null이면 아직 Room을 읽는 중이다.
 *
 * @property consentOff AI 피드백 동의가 꺼졌거나 재동의가 필요하다. 목록 위에 동의 안내를 보인다(018 US5)
 */
data class WeeklyReportListState(
    val items: List<WeeklyReportListItem>? = null,
    val consentOff: Boolean = false,
)

/**
 * 018 주간 리포트 목록(FR-028). 들어올 때 서버 변경분을 한 번 받는다. 화면은 Room 값만 그린다.
 *
 * @param aiFeedbackConsentOn 기기에 저장된 AI 피드백 동의가 지금 유효한지(010 동의 상태). 꺼지면 목록 위에 안내를 보이고 이전 리포트는 그대로 둔다
 */
class WeeklyReportListViewModel(
    private val reports: WeeklyReportRepository,
    aiFeedbackConsentOn: Flow<Boolean> = flowOf(true),
) : ViewModel() {
    val state: StateFlow<WeeklyReportListState> =
        combine(reports.observeList(), aiFeedbackConsentOn) { items, consentOn ->
            WeeklyReportListState(items, consentOff = !consentOn)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), WeeklyReportListState())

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
    /** Room에 없어 단건 조회를 했는데 결과가 없음·실패면 그 값. 조회 중이거나 리포트가 있으면 null이다. */
    val refresh: WeeklyReportRefresh? = null,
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
                mutableState.value =
                    mutableState.value.copy(report = report, loaded = true, refresh = mutableState.value.refresh.takeIf { report == null })
                if (report == null && !refreshed) {
                    refreshed = true
                    refreshOnce()
                }
                markReadIfShown()
            }
        }
    }

    private var retryJob: Job? = null

    /** 불러오지 못했을 때 화면의 "다시 시도". 조회 중에 또 누르면 무시한다. */
    fun retry() {
        if (state.value.report != null || retryJob?.isActive == true) return
        retryJob = viewModelScope.launch { refreshOnce() }
    }

    // 조회 중에는 refresh를 비워 "불러오는 중"을 보이고, 끝났는데 리포트가 없으면 없음·실패를 남긴다(S15P31E104-607).
    private suspend fun refreshOnce() {
        mutableState.value = mutableState.value.copy(refresh = null)
        val result = reports.refresh(weekStart)
        if (result != WeeklyReportRefresh.FOUND && state.value.report == null) {
            mutableState.value = mutableState.value.copy(refresh = result)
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
