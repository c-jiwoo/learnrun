package com.learnrun.core.data.records

import androidx.room.Dao
import androidx.room.Query
import com.learnrun.core.domain.records.ViewOrigin
import kotlinx.coroutines.flow.Flow
import java.time.Instant

@Dao
interface RunResultViewDao {
    @Query(
        """
        SELECT r.id FROM runs r INNER JOIN run_completion_origins c ON c.run_id = r.id
        WHERE r.user_id = :userId AND r.ended_at IS NOT NULL AND c.origin = 'SYNC_RESTORE'
          AND NOT EXISTS (SELECT 1 FROM run_result_views v WHERE v.run_id = r.id)
    """,
    )
    fun observeUnseenRestores(userId: String): Flow<List<String>>

    /** 출처가 확인된 복원만 처리한다. 과거 SYNCED 기록에서 출처를 추정하지 않는다. */
    @Query(
        """
        INSERT OR IGNORE INTO run_result_views(run_id, first_viewed_at, origin)
        SELECT r.id, :at, 'RESTORE' FROM runs r INNER JOIN run_completion_origins c ON c.run_id = r.id
        WHERE r.user_id = :userId AND r.ended_at IS NOT NULL AND c.origin = 'SYNC_RESTORE'
    """,
    )
    suspend fun recoverRestored(
        userId: String,
        at: Instant,
    )

    @Query(
        """
        INSERT OR IGNORE INTO run_result_views(run_id, first_viewed_at, origin)
        SELECT id, :at, :origin FROM runs
        WHERE id = :runId AND user_id = :userId AND ended_at IS NOT NULL
    """,
    )
    suspend fun markSeen(
        userId: String,
        runId: String,
        at: Instant,
        origin: ViewOrigin,
    )

    @Query(
        """
        SELECT v.* FROM run_result_views v INNER JOIN runs r ON r.id = v.run_id
        WHERE r.user_id = :userId AND r.id = :runId
    """,
    )
    suspend fun get(
        userId: String,
        runId: String,
    ): RunResultViewEntity?

    @Query(
        """
        SELECT r.id FROM completed_records r
        WHERE r.user_id = :userId AND NOT EXISTS (SELECT 1 FROM run_result_views v WHERE v.run_id = r.id)
    """,
    )
    fun observeNewResultIds(userId: String): Flow<List<String>>
}
