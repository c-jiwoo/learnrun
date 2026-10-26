package com.learnrun.core.data.records

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Upsert
import com.learnrun.core.data.db.entity.run.RunCadenceSampleEntity
import com.learnrun.core.data.db.entity.run.RunEntity
import com.learnrun.core.data.db.entity.run.RunPauseEntity
import kotlinx.coroutines.flow.Flow

/** 경로·심박 등 다른 하위 표를 읽지 않고 케이던스 계산에 필요한 원본만 가져온다. */
data class CadenceProjectionInput(
    @Embedded val run: RunEntity,
    @Relation(parentColumn = "id", entityColumn = "run_id")
    val samples: List<RunCadenceSampleEntity>,
    @Relation(parentColumn = "id", entityColumn = "run_id")
    val pauses: List<RunPauseEntity>,
)

@Dao
interface RunCadenceSummaryDao {
    /** revision이 바뀐 캐시는 재계산 전에도 조회 결과로 내보내지 않는다. */
    @Query(
        """
        SELECT summary.* FROM run_cadence_summaries AS summary
        INNER JOIN runs AS run ON run.id = summary.run_id
        WHERE run.user_id = :userId AND run.id = :runId AND run.ended_at IS NOT NULL
          AND summary.tracking_revision = COALESCE(run.tracking_revision, 0)
          AND summary.tracking_local_revision = run.tracking_local_revision
        """,
    )
    suspend fun getCurrent(
        userId: String,
        runId: String,
    ): RunCadenceSummaryEntity?

    @Query(
        """
        SELECT summary.* FROM run_cadence_summaries AS summary
        INNER JOIN runs AS run ON run.id = summary.run_id
        WHERE run.user_id = :userId AND run.id IN (:runIds) AND run.ended_at IS NOT NULL
          AND summary.tracking_revision = COALESCE(run.tracking_revision, 0)
          AND summary.tracking_local_revision = run.tracking_local_revision
        """,
    )
    suspend fun getCurrentBatch(
        userId: String,
        runIds: List<String>,
    ): List<RunCadenceSummaryEntity>

    @Transaction
    @Query("SELECT * FROM runs WHERE user_id = :userId AND id IN (:runIds) AND ended_at IS NOT NULL")
    suspend fun getInputs(
        userId: String,
        runIds: List<String>,
    ): List<CadenceProjectionInput>

    @Transaction
    @Query("SELECT * FROM runs WHERE user_id = :userId AND id = :runId AND ended_at IS NOT NULL")
    suspend fun getInput(
        userId: String,
        runId: String,
    ): CadenceProjectionInput?

    @Transaction
    @Query("SELECT * FROM runs WHERE user_id = :userId AND id = :runId AND ended_at IS NOT NULL")
    fun observeInput(
        userId: String,
        runId: String,
    ): Flow<CadenceProjectionInput?>

    @Upsert
    suspend fun upsert(summary: RunCadenceSummaryEntity)

    @Upsert
    suspend fun upsertAll(summaries: List<RunCadenceSummaryEntity>)

    @Query("DELETE FROM run_cadence_summaries WHERE run_id IN (:runIds) AND run_id IN (SELECT id FROM runs WHERE user_id = :userId)")
    suspend fun deleteAll(
        userId: String,
        runIds: List<String>,
    )

    @Query("DELETE FROM run_cadence_summaries WHERE run_id = :runId AND run_id IN (SELECT id FROM runs WHERE user_id = :userId)")
    suspend fun delete(
        userId: String,
        runId: String,
    )
}
