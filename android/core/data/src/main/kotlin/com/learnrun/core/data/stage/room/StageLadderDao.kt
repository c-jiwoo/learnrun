package com.learnrun.core.data.stage.room

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface StageLadderDao {
    // 같은 id는 충돌로 돌려준다. 기존 사다리 내용을 덮어쓰거나 충돌을 무시하지 않는다.
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(ladder: StageLadderEntity)

    @Upsert
    suspend fun restore(ladder: StageLadderEntity)

    @Query("SELECT * FROM stage_ladders WHERE id = :id")
    suspend fun get(id: String): StageLadderEntity?

    @Query("SELECT * FROM stage_ladders WHERE id = :id")
    fun observe(id: String): Flow<StageLadderEntity?>

    @Query("SELECT * FROM stage_ladders WHERE user_id = :userId ORDER BY applied_at, id")
    suspend fun list(userId: String): List<StageLadderEntity>

    @Query("SELECT * FROM stage_ladders WHERE user_id = :userId ORDER BY applied_at, id")
    fun observeAll(userId: String): Flow<List<StageLadderEntity>>
}
