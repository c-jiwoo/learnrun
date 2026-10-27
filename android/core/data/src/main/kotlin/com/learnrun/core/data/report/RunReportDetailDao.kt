package com.learnrun.core.data.report

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import java.time.Instant

@Dao
interface RunReportDetailDao {
    @Upsert
    suspend fun upsert(detail: RunReportDetailEntity)

    @Query("SELECT * FROM run_report_details WHERE run_id = :runId")
    suspend fun get(runId: String): RunReportDetailEntity?

    @Query("SELECT * FROM run_report_details WHERE run_id = :runId")
    fun observe(runId: String): Flow<RunReportDetailEntity?>

    /** 처음 확정한 시각만 남긴다. 바꾼 행 수를 돌려준다. */
    @Query(
        "UPDATE run_report_details SET recommendation_closed_at = :closedAt " +
            "WHERE run_id = :runId AND recommendation_closed_at IS NULL",
    )
    suspend fun closeRecommendation(
        runId: String,
        closedAt: Instant,
    ): Int

    @Query("DELETE FROM run_report_details WHERE run_id = :runId")
    suspend fun delete(runId: String): Int

    @Query("SELECT EXISTS(SELECT 1 FROM runs WHERE id = :runId)")
    suspend fun runExists(runId: String): Boolean
}
