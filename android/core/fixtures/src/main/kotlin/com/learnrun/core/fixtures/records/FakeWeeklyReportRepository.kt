package com.learnrun.core.fixtures.records

import com.learnrun.core.domain.weeklyreport.WeeklyReport
import com.learnrun.core.domain.weeklyreport.WeeklyReportListItem
import com.learnrun.core.domain.weeklyreport.WeeklyReportRefresh
import com.learnrun.core.domain.weeklyreport.WeeklyReportRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.LocalDate

/** 018 주간 리포트 port fake. 읽기는 메모리 값만 쓰고, 읽음·단건 조회·증분 조회 호출은 기록한다. */
class FakeWeeklyReportRepository(
    initial: List<WeeklyReport> = emptyList(),
    read: Set<LocalDate> = emptySet(),
) : WeeklyReportRepository {
    private val reports = MutableStateFlow(initial.associateBy { it.weekStart })
    private val readWeeks = MutableStateFlow(read)
    private val refreshed = mutableListOf<LocalDate>()
    val refreshRequests: List<LocalDate> get() = refreshed.toList()
    var syncCalls: Int = 0
        private set

    /** 리포트를 넣거나 바꾼다. 늦게 도착한 단건 조회·다시 만든 리포트를 흉내 낸다. */
    fun put(report: WeeklyReport) {
        reports.value = reports.value + (report.weekStart to report)
    }

    fun isRead(weekStart: LocalDate): Boolean = weekStart in readWeeks.value

    override fun observeList(): Flow<List<WeeklyReportListItem>> =
        combine(reports, readWeeks) { map, read ->
            map.values
                .sortedByDescending { it.weekStart }
                .map { WeeklyReportListItem(it.weekStart, it.summary.runCount, it.summary.distanceMeters, isNew = it.weekStart !in read) }
        }.distinctUntilChanged()

    override fun observe(weekStart: LocalDate): Flow<WeeklyReport?> = reports.map { it[weekStart] }.distinctUntilChanged()

    /** 다음 단건 조회 결과. null이면 메모리에 있으면 FOUND, 없으면 MISSING이다. */
    var refreshResult: WeeklyReportRefresh? = null

    override suspend fun refresh(weekStart: LocalDate): WeeklyReportRefresh {
        refreshed += weekStart
        return refreshResult ?: if (weekStart in reports.value) WeeklyReportRefresh.FOUND else WeeklyReportRefresh.MISSING
    }

    override suspend fun markRead(weekStart: LocalDate) {
        if (weekStart in reports.value) readWeeks.value = readWeeks.value + weekStart
    }

    override suspend fun syncChanges() {
        syncCalls++
    }
}
