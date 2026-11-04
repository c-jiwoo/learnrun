package com.learnrun.core.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import com.learnrun.core.data.db.entity.LadderReplacementHistoryEntity
import com.learnrun.core.data.db.entity.LadderReservationEntity
import com.learnrun.core.data.db.entity.MeasurementResultEntity
import com.learnrun.core.data.db.entity.StageStateEntity
import kotlinx.coroutines.flow.Flow

/** 스테이지·측정·사다리 예약·교체 이력(data-model 4·9·10·11절). */
@Dao
interface StageDao {
    @Upsert
    suspend fun upsertStage(stage: StageStateEntity)

    @Query("SELECT * FROM stage_states WHERE user_id = :userId")
    suspend fun getStage(userId: String): StageStateEntity?

    @Query("SELECT * FROM stage_states WHERE user_id = :userId")
    fun observeStage(userId: String): Flow<StageStateEntity?>

    @Upsert
    suspend fun upsertMeasurements(rows: List<MeasurementResultEntity>)

    @Query("SELECT * FROM measurement_results WHERE id = :id")
    suspend fun getMeasurement(id: String): MeasurementResultEntity?

    @Query("SELECT * FROM measurement_results WHERE run_id = :runId")
    suspend fun getMeasurementByRun(runId: String): MeasurementResultEntity?

    @Query("SELECT * FROM measurement_results WHERE user_id = :userId ORDER BY measured_at DESC, id")
    fun observeMeasurements(userId: String): Flow<List<MeasurementResultEntity>>

    @Upsert
    suspend fun upsertReservations(rows: List<LadderReservationEntity>)

    @Query("SELECT * FROM ladder_reservations WHERE id = :id")
    suspend fun getReservation(id: String): LadderReservationEntity?

    @Query("SELECT * FROM ladder_reservations WHERE user_id = :userId ORDER BY rowid")
    suspend fun listReservations(userId: String): List<LadderReservationEntity>

    @Query("SELECT * FROM ladder_reservations WHERE user_id = :userId ORDER BY rowid")
    fun observeReservations(userId: String): Flow<List<LadderReservationEntity>>

    // append-only. 같은 id가 다시 오면 기존 행을 그대로 둔다.
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertHistory(rows: List<LadderReplacementHistoryEntity>)

    @Query("SELECT * FROM ladder_replacement_history WHERE id = :id")
    suspend fun getHistory(id: String): LadderReplacementHistoryEntity?

    @Query("SELECT * FROM ladder_replacement_history WHERE user_id = :userId ORDER BY applied_at, id")
    fun observeHistory(userId: String): Flow<List<LadderReplacementHistoryEntity>>
}
