package com.learnrun.core.data.report

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface RunUploadHoldDao {
    // 같은 run을 다시 넣어도 처음 시각을 지킨다.
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(hold: RunUploadHoldEntity)

    @Query("SELECT EXISTS(SELECT 1 FROM run_upload_holds WHERE run_id = :runId)")
    suspend fun exists(runId: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM run_upload_holds WHERE run_id = :runId)")
    fun observeExists(runId: String): Flow<Boolean>

    /** 001 sync가 보내지 않고 남길 run id. */
    @Query("SELECT run_id FROM run_upload_holds")
    suspend fun heldRunIds(): List<String>

    /** 지운 행 수를 돌려준다. */
    @Query("DELETE FROM run_upload_holds WHERE run_id = :runId")
    suspend fun delete(runId: String): Int

    /** 지운 행 수를 돌려준다. */
    @Query("DELETE FROM run_upload_holds")
    suspend fun deleteAll(): Int
}
