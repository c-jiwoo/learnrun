package com.learnrun.core.data.records

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface WeightRecordDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(record: WeightRecordEntity)

    @Query("SELECT * FROM weight_records WHERE user_id = :userId ORDER BY local_date, measured_at, id")
    fun observeAll(userId: String): Flow<List<WeightRecordEntity>>

    @Query("SELECT * FROM weight_records WHERE user_id = :userId ORDER BY local_date, measured_at, id")
    suspend fun listAll(userId: String): List<WeightRecordEntity>

    @Query("SELECT * FROM weight_records WHERE user_id = :userId AND source = 'HEALTH_CONNECT' AND external_record_id = :externalRecordId")
    suspend fun healthConnectRecord(
        userId: String,
        externalRecordId: String,
    ): WeightRecordEntity?
}
