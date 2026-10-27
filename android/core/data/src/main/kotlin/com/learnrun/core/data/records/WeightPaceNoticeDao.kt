package com.learnrun.core.data.records

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

@Dao
interface WeightPaceNoticeDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(row: WeightPaceNoticeEntity): Long

    @Query("SELECT EXISTS(SELECT 1 FROM weight_pace_notices WHERE user_id = :userId AND belonging_week = :week)")
    fun observeShown(
        userId: String,
        week: LocalDate,
    ): Flow<Boolean>
}
