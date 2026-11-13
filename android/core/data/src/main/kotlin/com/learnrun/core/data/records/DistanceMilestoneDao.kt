package com.learnrun.core.data.records

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import java.time.Instant

@Dao
interface DistanceMilestoneDao {
    // 기록 탭 누적 거리 카드. 무효 측정은 빼고 기록 목록에는 남긴다(S15P31E104-579).
    // 이정표 처리([processedTotal])는 측정이 끝나는 순간 돌아 무효 판정 전일 수 있어 이 조건을 넣지 않는다.
    @Query(
        "SELECT COALESCE(SUM(r.distance_meters), 0) FROM runs r WHERE r.user_id = :userId AND r.ended_at IS NOT NULL " +
            "AND NOT EXISTS (SELECT 1 FROM run_upload_holds h WHERE h.run_id = r.id) " +
            "AND NOT EXISTS (SELECT 1 FROM measurement_results m WHERE m.run_id = r.id AND m.user_id = r.user_id AND m.valid = 0)",
    )
    fun observeTotal(userId: String): Flow<Double>

    // 미처리 완료는 아래 순서대로 더한다. 버퍼에 쌓인 다른 완료를 미리 합산하지 않는다.
    @Query(
        "SELECT COALESCE(SUM(r.distance_meters), 0) FROM runs r WHERE r.user_id = :userId AND r.ended_at IS NOT NULL " +
            "AND NOT EXISTS (SELECT 1 FROM run_upload_holds h WHERE h.run_id = r.id) " +
            "AND NOT EXISTS (SELECT 1 FROM run_completion_origins o WHERE o.run_id = r.id " +
            "AND o.origin IN ('LOCAL_FINISH', 'WATCH_TRANSFER') " +
            "AND NOT EXISTS (SELECT 1 FROM milestone_completions m WHERE m.run_id = r.id))",
    )
    suspend fun processedTotal(userId: String): Double

    @Query(
        "SELECT m.* FROM distance_milestones m JOIN runs r ON r.id = m.run_id AND r.user_id = m.user_id WHERE m.user_id = :userId AND m.run_id = :runId ORDER BY m.target_key",
    )
    fun observeForRun(
        userId: String,
        runId: String,
    ): Flow<List<DistanceMilestoneEntity>>

    @Query("SELECT * FROM distance_milestones WHERE user_id = :userId AND target_key = :targetKey")
    suspend fun get(
        userId: String,
        targetKey: String,
    ): DistanceMilestoneEntity?

    @Query("SELECT target_key FROM distance_milestones WHERE user_id = :userId")
    suspend fun keys(userId: String): List<String>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(row: DistanceMilestoneEntity)

    @Update
    suspend fun update(row: DistanceMilestoneEntity)

    @Query("DELETE FROM distance_milestones WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE distance_milestones SET celebrated_at = :at, sync_state = 'PENDING' WHERE id = :id AND celebrated_at IS NULL")
    suspend fun celebrate(
        id: String,
        at: Instant,
    ): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun markProcessed(row: MilestoneCompletionEntity): Long

    @Query(
        "SELECT r.id FROM runs r JOIN run_completion_origins o ON r.id = o.run_id LEFT JOIN milestone_completions m ON m.run_id = r.id LEFT JOIN run_upload_holds h ON h.run_id = r.id WHERE r.user_id = :userId AND r.ended_at IS NOT NULL AND o.origin IN ('LOCAL_FINISH', 'WATCH_TRANSFER') AND m.run_id IS NULL AND h.run_id IS NULL ORDER BY r.started_at, r.id",
    )
    fun observeUnprocessed(userId: String): Flow<List<String>>

    @Query(
        "SELECT r.id FROM runs r JOIN run_completion_origins o ON r.id = o.run_id LEFT JOIN milestone_completions m ON m.run_id = r.id LEFT JOIN run_upload_holds h ON h.run_id = r.id WHERE r.user_id = :userId AND r.ended_at IS NOT NULL AND o.origin IN ('LOCAL_FINISH', 'WATCH_TRANSFER') AND m.run_id IS NULL AND h.run_id IS NULL ORDER BY r.started_at, r.id",
    )
    suspend fun unprocessed(userId: String): List<String>
}
