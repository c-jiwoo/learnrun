package com.learnrun.core.data.prerun.room

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert

@Dao
interface PreRunDraftDao {
    @Upsert
    suspend fun upsert(draft: PreRunDraftEntity)

    @Query("SELECT * FROM prerun_drafts WHERE user_id = :userId")
    suspend fun get(userId: String): PreRunDraftEntity?

    @Query("DELETE FROM prerun_drafts WHERE user_id = :userId")
    suspend fun delete(userId: String)

    @Query("SELECT COUNT(*) FROM prerun_drafts")
    suspend fun count(): Int
}
