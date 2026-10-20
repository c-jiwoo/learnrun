package com.learnrun.core.data.prerun.room

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert

@Dao
interface WeatherCacheDao {
    @Upsert
    suspend fun upsert(cache: WeatherCacheEntity)

    @Query("SELECT * FROM weather_cache WHERE user_id = :userId")
    suspend fun get(userId: String): WeatherCacheEntity?

    @Query("DELETE FROM weather_cache WHERE user_id = :userId")
    suspend fun delete(userId: String)
}
