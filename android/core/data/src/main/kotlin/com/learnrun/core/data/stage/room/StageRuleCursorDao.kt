package com.learnrun.core.data.stage.room

import androidx.room.Dao
import androidx.room.Query
import androidx.room.TypeConverters
import androidx.room.Upsert
import com.learnrun.core.data.db.Converters
import kotlinx.coroutines.flow.Flow

@Dao
@TypeConverters(Converters::class)
interface StageRuleCursorDao {
    @Upsert
    suspend fun upsert(cursor: StageRuleCursorEntity)

    @Query("SELECT * FROM stage_rule_cursor WHERE user_id = :userId")
    suspend fun get(userId: String): StageRuleCursorEntity?

    @Query("SELECT * FROM stage_rule_cursor WHERE user_id = :userId")
    fun observe(userId: String): Flow<StageRuleCursorEntity?>
}
