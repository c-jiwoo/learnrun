package com.learnrun.core.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.learnrun.core.data.db.entity.JourneyEntity
import kotlinx.coroutines.flow.Flow

@Dao
abstract class JourneyDao {
    @Upsert
    protected abstract suspend fun upsertRows(rows: List<JourneyEntity>)

    /** 이전 여정 종료와 새 여정 생성을 한 묶음으로 받고, 활성 여정이 겹치면 전부 되돌린다. */
    @Transaction
    open suspend fun upsertJourneys(rows: List<JourneyEntity>) {
        upsertRows(rows)
        for (userId in rows.map { it.userId }.distinct()) {
            require(activeCount(userId) <= 1) { "ACTIVE_JOURNEY_ALREADY_EXISTS" }
        }
    }

    @Query("SELECT COUNT(*) FROM journeys WHERE user_id = :userId AND ended_at IS NULL")
    protected abstract suspend fun activeCount(userId: String): Int

    @Query("SELECT * FROM journeys WHERE id = :id")
    abstract suspend fun getJourney(id: String): JourneyEntity?

    @Query("SELECT * FROM journeys WHERE user_id = :userId ORDER BY started_at, id")
    abstract suspend fun listJourneys(userId: String): List<JourneyEntity>

    @Query("SELECT * FROM journeys WHERE user_id = :userId ORDER BY started_at, id")
    abstract fun observeJourneys(userId: String): Flow<List<JourneyEntity>>
}
