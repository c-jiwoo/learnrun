package com.learnrun.core.domain.weeklyreport

import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/**
 * 018 주간 리포트 port(contracts/android-interfaces.md). 화면은 Room만 읽고, 서버 값은 증분 조회·단건 조회로 채운다. 읽음 표시는 로컬에
 * 먼저 남기고 001 outbox로 보낸다. 011 주간 리포트 목록·상세와 푸시 탭이 쓴다.
 */
interface WeeklyReportRepository {
    /** 최신 주부터. 아직 열지 않은 리포트는 [WeeklyReportListItem.isNew]. */
    fun observeList(): Flow<List<WeeklyReportListItem>>

    /** 그 주 리포트. Room에 없으면 null. */
    fun observe(weekStart: LocalDate): Flow<WeeklyReport?>

    /** 푸시로 열었는데 Room에 없을 때 단건 조회. 서버에 없으면(404) 아무것도 저장하지 않는다. */
    suspend fun refresh(weekStart: LocalDate)

    /** 처음 연 시각을 한 번만 남기고 outbox로 보낸다. 이미 읽었으면 아무것도 하지 않는다. */
    suspend fun markRead(weekStart: LocalDate)

    /** 001 동기화가 성공한 뒤 이어서 부르는 증분 조회. */
    suspend fun syncChanges()
}
