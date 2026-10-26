package com.learnrun.core.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.learnrun.core.data.db.entity.run.RunCompletionOriginEntity

@Dao
interface RunCompletionOriginDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(origin: RunCompletionOriginEntity)

    @Query("SELECT * FROM run_completion_origins WHERE run_id = :runId")
    suspend fun get(runId: String): RunCompletionOriginEntity?
}
