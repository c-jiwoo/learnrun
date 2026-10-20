package com.learnrun.core.data.onboarding

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface OnboardingProgressDao {
    @Upsert
    suspend fun upsert(progress: OnboardingProgressEntity)

    @Query("SELECT * FROM onboarding_progress WHERE user_id = :userId")
    suspend fun get(userId: String): OnboardingProgressEntity?

    @Query("SELECT * FROM onboarding_progress WHERE user_id = :userId")
    fun observe(userId: String): Flow<OnboardingProgressEntity?>
}
