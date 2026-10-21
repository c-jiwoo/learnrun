package com.learnrun.core.data.report

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.learnrun.core.domain.report.card.CardKind
import kotlinx.coroutines.flow.Flow
import java.time.Instant

@Dao
interface RecordCardDao {
    @Upsert
    suspend fun upsert(card: RecordCardEntity)

    @Query("SELECT * FROM record_cards WHERE run_id = :runId AND kind = :kind")
    suspend fun get(
        runId: String,
        kind: CardKind,
    ): RecordCardEntity?

    /** 앨범이 `PHOTO`를 먼저 보이므로 `PHOTO`, `AUTO` 순서다. */
    @Query("SELECT * FROM record_cards WHERE run_id = :runId ORDER BY CASE kind WHEN 'PHOTO' THEN 0 ELSE 1 END")
    fun observe(runId: String): Flow<List<RecordCardEntity>>

    @Query("DELETE FROM record_cards WHERE id = :id")
    suspend fun delete(id: String)

    /** 바꾼 행 수를 돌려준다. */
    @Query("UPDATE record_cards SET shared_at = :sharedAt WHERE id = :id")
    suspend fun markShared(
        id: String,
        sharedAt: Instant,
    ): Int

    @Query("SELECT EXISTS(SELECT 1 FROM runs WHERE id = :runId)")
    suspend fun runExists(runId: String): Boolean
}
