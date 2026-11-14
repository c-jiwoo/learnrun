package com.learnrun.core.data.engagement.room

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

@Dao
interface XpAwardDao {
    @Query("SELECT * FROM xp_awards WHERE user_id = :userId AND run_id = :runId")
    suspend fun byRun(
        userId: String,
        runId: String,
    ): XpAwardEntity?

    @Query("SELECT * FROM xp_awards WHERE user_id = :userId AND run_id = :runId")
    fun observeByRun(
        userId: String,
        runId: String,
    ): Flow<XpAwardEntity?>

    @Query("SELECT COALESCE(SUM(amount), 0) FROM xp_awards WHERE user_id = :userId")
    fun observeTotal(userId: String): Flow<Int>

    @Query("SELECT * FROM xp_awards WHERE user_id = :userId ORDER BY earned_at")
    fun observeAll(userId: String): Flow<List<XpAwardEntity>>

    @Query("SELECT * FROM xp_awards WHERE user_id = :userId AND belonging_week = :week ORDER BY earned_at")
    fun observeWeek(
        userId: String,
        week: LocalDate,
    ): Flow<List<XpAwardEntity>>

    /** 같은 날(run 시작 지역 날짜) 다른 측정에 이미 측정 XP가 있는지. 측정 XP는 하루 1회다(S15P31E104-580). */
    @Query(
        "SELECT EXISTS (SELECT 1 FROM xp_awards a JOIN runs r ON r.id = a.run_id AND r.user_id = a.user_id " +
            "WHERE a.user_id = :userId AND a.run_kind = 'ASSESSMENT' AND a.amount > 0 AND a.run_id != :runId " +
            "AND r.start_local_date = :localDate)",
    )
    suspend fun hasAssessmentAwardOn(
        userId: String,
        localDate: LocalDate,
        runId: String,
    ): Boolean

    /** 같은 run 행이 있으면 무시한다(FR-004). */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(award: XpAwardEntity): Long

    @Upsert
    suspend fun upsert(award: XpAwardEntity)

    @Query("DELETE FROM xp_awards WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface StreakDao {
    @Query("SELECT * FROM streak_weeks WHERE user_id = :userId ORDER BY week_start")
    suspend fun weeks(userId: String): List<StreakWeekEntity>

    @Query("SELECT * FROM streak_weeks WHERE user_id = :userId AND sync_state != 'SYNCED' ORDER BY week_start")
    suspend fun unsyncedWeeks(userId: String): List<StreakWeekEntity>

    @Upsert
    suspend fun upsertWeeks(weeks: List<StreakWeekEntity>)

    @Query("SELECT * FROM streak_state WHERE user_id = :userId")
    suspend fun state(userId: String): StreakStateEntity?

    @Query("SELECT * FROM streak_state WHERE user_id = :userId")
    fun observeState(userId: String): Flow<StreakStateEntity?>

    @Upsert
    suspend fun upsertState(state: StreakStateEntity)
}

@Dao
interface NotificationSettingsDao {
    @Query("SELECT * FROM notification_settings WHERE user_id = :userId")
    suspend fun get(userId: String): NotificationSettingsEntity?

    @Query("SELECT * FROM notification_settings WHERE user_id = :userId")
    fun observe(userId: String): Flow<NotificationSettingsEntity?>

    @Upsert
    suspend fun upsert(settings: NotificationSettingsEntity)
}

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminder_schedule WHERE user_id = :userId")
    suspend fun schedule(userId: String): ReminderScheduleEntity?

    @Query("SELECT * FROM reminder_schedule WHERE user_id = :userId")
    fun observeSchedule(userId: String): Flow<ReminderScheduleEntity?>

    @Upsert
    suspend fun upsertSchedule(schedule: ReminderScheduleEntity)

    /** 같은 PK(같은 firedAt)는 다시 넣지 않는다. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertLog(log: ReminderLogEntity): Long

    @Query("SELECT * FROM reminder_logs WHERE user_id = :userId AND synced = 0 ORDER BY fired_at LIMIT :limit")
    suspend fun unsyncedLogs(
        userId: String,
        limit: Int,
    ): List<ReminderLogEntity>

    @Query("SELECT * FROM reminder_logs WHERE user_id = :userId AND local_date = :date ORDER BY fired_at")
    suspend fun logsOn(
        userId: String,
        date: LocalDate,
    ): List<ReminderLogEntity>

    @Query(
        "UPDATE reminder_logs SET synced = 1 " +
            "WHERE user_id = :userId AND device_id = :deviceId AND local_date = :date AND fired_at = :firedAtMillis",
    )
    suspend fun markSynced(
        userId: String,
        deviceId: String,
        date: LocalDate,
        firedAtMillis: Long,
    )
}

@Dao
interface RunArrivalDao {
    /** 처음 본 시각만 남긴다. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(arrival: RunArrivalEntity): Long

    @Query("SELECT * FROM run_arrivals WHERE run_id IN (:runIds)")
    suspend fun byRuns(runIds: List<String>): List<RunArrivalEntity>
}
