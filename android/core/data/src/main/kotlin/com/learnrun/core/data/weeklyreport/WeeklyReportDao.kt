package com.learnrun.core.data.weeklyreport

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.LocalDate

@Dao
interface WeeklyReportDao {
    @Upsert
    suspend fun upsert(report: WeeklyReportEntity)

    @Query("SELECT * FROM weekly_reports WHERE week_start = :weekStart")
    suspend fun get(weekStart: LocalDate): WeeklyReportEntity?

    @Query("SELECT * FROM weekly_reports WHERE week_start = :weekStart")
    fun observe(weekStart: LocalDate): Flow<WeeklyReportEntity?>

    /** 최신 주부터. */
    @Query("SELECT * FROM weekly_reports ORDER BY week_start DESC")
    fun observeAll(): Flow<List<WeeklyReportEntity>>

    /**
     * 응답 역전을 막도록 revision 확인과 저장을 묶는다. 서버 revision이 같거나 낮으면 버린다. 로컬에서 먼저 남긴 읽음 시각은 서버가 아직 모르면
     * 지키고, 서버 값이 있으면 그 값을 쓴다(처음 값 유지). 저장했으면 true.
     */
    @Transaction
    suspend fun upsertIfNewer(report: WeeklyReportEntity): Boolean {
        val current = get(report.weekStart)
        if (current != null && report.revision <= current.revision) return false
        upsert(report.copy(readAt = report.readAt ?: current?.readAt))
        return true
    }

    /** 처음 연 시각만 남긴다. 바꾼 행 수를 돌려준다. */
    @Query("UPDATE weekly_reports SET read_at = :at WHERE week_start = :weekStart AND read_at IS NULL")
    suspend fun markRead(
        weekStart: LocalDate,
        at: Instant,
    ): Int
}
