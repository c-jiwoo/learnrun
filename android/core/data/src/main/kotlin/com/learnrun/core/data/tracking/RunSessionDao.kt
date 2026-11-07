package com.learnrun.core.data.tracking

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import com.learnrun.core.data.db.entity.run.RunEntity
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.MetronomeSetting
import com.learnrun.core.domain.tracking.MetronomeTargetSource
import com.learnrun.core.domain.tracking.RunPolicyKey
import com.learnrun.core.domain.tracking.RunSessionRecord
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.domain.tracking.RunWarnings
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.util.UUID

/**
 * 진행 중 달리기 재개용 로컬 상태(006 data-model 1절). 동기화하지 않는다. run이 지워지면 같이 지운다.
 * 휴대폰에 행이 하나만 있어야 하므로 [slot]을 늘 0으로 두고 unique로 막는다.
 */
@Entity(
    tableName = "run_sessions",
    foreignKeys = [ForeignKey(RunEntity::class, ["id"], ["run_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["slot"], unique = true)],
)
data class RunSessionEntity(
    @PrimaryKey @ColumnInfo(name = "run_id") val runId: String,
    @ColumnInfo(name = "slot") val slot: Int = 0,
    @ColumnInfo(name = "policy") val policy: RunPolicyKey,
    @ColumnInfo(name = "kind") val kind: RunKind,
    @ColumnInfo(name = "mode") val mode: RunMode,
    @ColumnInfo(name = "state") val state: RunSessionState,
    @ColumnInfo(name = "pause_kind") val pauseKind: PauseKind?,
    @ColumnInfo(name = "paused_at") val pausedAt: Instant?,
    @ColumnInfo(name = "started_at") val startedAt: Instant,
    @ColumnInfo(name = "start_elapsed_nanos") val startElapsedNanos: Long,
    @ColumnInfo(name = "boot_count") val bootCount: Int,
    @ColumnInfo(name = "last_checkpoint_at") val lastCheckpointAt: Instant,
    @ColumnInfo(name = "last_checkpoint_elapsed_nanos") val lastCheckpointElapsedNanos: Long,
    @ColumnInfo(name = "elapsed_ms") val elapsedMs: Long,
    @ColumnInfo(name = "moving_ms") val movingMs: Long,
    @ColumnInfo(name = "distance_meters") val distanceMeters: Double,
    @ColumnInfo(name = "current_continuous_ms") val currentContinuousMs: Long,
    @ColumnInfo(name = "max_continuous_moving_ms") val maxContinuousMovingMs: Long?,
    @ColumnInfo(name = "duration_goal_achieved") val durationGoalAchieved: Boolean?,
    @ColumnInfo(name = "goal_completed_at") val goalCompletedAt: Instant?,
    @ColumnInfo(name = "next_split_index") val nextSplitIndex: Int,
    @ColumnInfo(name = "last_point_seq") val lastPointSeq: Int,
    @ColumnInfo(name = "last_cadence_seq") val lastCadenceSeq: Int,
    @ColumnInfo(name = "last_heart_rate_seq") val lastHeartRateSeq: Int,
    @ColumnInfo(name = "last_segment_seq") val lastSegmentSeq: Int,
    @ColumnInfo(name = "step_counter_base") val stepCounterBase: Double?,
    @ColumnInfo(name = "cadence_source") val cadenceSource: CadenceSource?,
    @ColumnInfo(name = "pace_coach_state") val paceCoachState: String?,
    @ColumnInfo(name = "metronome_enabled") val metronomeEnabled: Boolean,
    @ColumnInfo(name = "metronome_target_spm") val metronomeTargetSpm: Int,
    @ColumnInfo(name = "metronome_target_source") val metronomeTargetSource: MetronomeTargetSource,
    @ColumnInfo(name = "metronome_user_turned_off") val metronomeUserTurnedOff: Boolean,
    @ColumnInfo(name = "policy_state") val policyState: String?,
    @ColumnInfo(name = "warning_battery_low") val warningBatteryLow: Boolean,
    @ColumnInfo(name = "warning_pause_long") val warningPauseLong: Boolean,
    @ColumnInfo(name = "warning_no_cadence") val warningNoCadence: Boolean,
    @ColumnInfo(name = "rule_version") val ruleVersion: String,
    @ColumnInfo(name = "app_gap_ms") val appGapMs: Long,
    @ColumnInfo(name = "finish_reason") val finishReason: FinishReason?,
    // 006 T195가 체크포인트 쓰기·복원을 연결한다. 이전 세션은 null이다.
    @ColumnInfo(name = "current_continuous_distance_meters") val currentContinuousDistanceMeters: Double? = null,
    @ColumnInfo(name = "max_continuous_distance_meters") val maxContinuousDistanceMeters: Double? = null,
)

@Dao
interface RunSessionDao {
    // 새 세션은 insert로만 만든다. slot unique 때문에 두 번째 세션은 실패한다(Upsert는 실패를 update로 삼켜 버린다).
    @Insert
    suspend fun insert(session: RunSessionEntity)

    @Upsert
    suspend fun upsert(session: RunSessionEntity)

    @Query("SELECT * FROM run_sessions LIMIT 1")
    suspend fun active(): RunSessionEntity?

    @Query("SELECT * FROM run_sessions LIMIT 1")
    fun observeActive(): Flow<RunSessionEntity?>

    @Query("SELECT * FROM run_sessions WHERE run_id = :runId")
    suspend fun get(runId: String): RunSessionEntity?

    @Query("DELETE FROM run_sessions WHERE run_id = :runId")
    suspend fun delete(runId: String)
}

fun RunSessionRecord.toEntity(): RunSessionEntity =
    RunSessionEntity(
        runId = runId.toString(),
        policy = policy,
        kind = kind,
        mode = mode,
        state = state,
        pauseKind = pauseKind,
        pausedAt = pausedAt,
        startedAt = startedAt,
        startElapsedNanos = startElapsedNanos,
        bootCount = bootCount,
        lastCheckpointAt = lastCheckpointAt,
        lastCheckpointElapsedNanos = lastCheckpointElapsedNanos,
        elapsedMs = elapsedMs,
        movingMs = movingMs,
        distanceMeters = distanceMeters,
        currentContinuousMs = currentContinuousMs,
        currentContinuousDistanceMeters = currentContinuousDistanceMeters,
        maxContinuousDistanceMeters = maxContinuousDistanceMeters,
        maxContinuousMovingMs = maxContinuousMovingMs,
        durationGoalAchieved = durationGoalAchieved,
        goalCompletedAt = goalCompletedAt,
        nextSplitIndex = nextSplitIndex,
        lastPointSeq = lastPointSeq,
        lastCadenceSeq = lastCadenceSeq,
        lastHeartRateSeq = lastHeartRateSeq,
        lastSegmentSeq = lastSegmentSeq,
        stepCounterBase = stepCounterBase,
        cadenceSource = cadenceSource,
        paceCoachState = paceCoachState,
        metronomeEnabled = metronome.enabled,
        metronomeTargetSpm = metronome.targetSpm,
        metronomeTargetSource = metronome.targetSource,
        metronomeUserTurnedOff = metronome.userTurnedOff,
        policyState = policyState,
        warningBatteryLow = warnings.batteryLow,
        warningPauseLong = warnings.pauseLong,
        warningNoCadence = warnings.noCadence,
        ruleVersion = ruleVersion,
        appGapMs = appGapMs,
        finishReason = finishReason,
    )

fun RunSessionEntity.toDomain(): RunSessionRecord =
    RunSessionRecord(
        runId = Id(UUID.fromString(runId)),
        policy = policy,
        kind = kind,
        mode = mode,
        state = state,
        pauseKind = pauseKind,
        pausedAt = pausedAt,
        startedAt = startedAt,
        startElapsedNanos = startElapsedNanos,
        bootCount = bootCount,
        lastCheckpointAt = lastCheckpointAt,
        lastCheckpointElapsedNanos = lastCheckpointElapsedNanos,
        elapsedMs = elapsedMs,
        movingMs = movingMs,
        distanceMeters = distanceMeters,
        currentContinuousMs = currentContinuousMs,
        currentContinuousDistanceMeters = currentContinuousDistanceMeters,
        maxContinuousDistanceMeters = maxContinuousDistanceMeters,
        maxContinuousMovingMs = maxContinuousMovingMs,
        durationGoalAchieved = durationGoalAchieved,
        goalCompletedAt = goalCompletedAt,
        nextSplitIndex = nextSplitIndex,
        lastPointSeq = lastPointSeq,
        lastCadenceSeq = lastCadenceSeq,
        lastHeartRateSeq = lastHeartRateSeq,
        lastSegmentSeq = lastSegmentSeq,
        stepCounterBase = stepCounterBase,
        cadenceSource = cadenceSource,
        paceCoachState = paceCoachState,
        metronome = MetronomeSetting(metronomeEnabled, metronomeTargetSpm, metronomeTargetSource, metronomeUserTurnedOff),
        policyState = policyState,
        warnings = RunWarnings(warningBatteryLow, warningPauseLong, warningNoCadence),
        ruleVersion = ruleVersion,
        appGapMs = appGapMs,
        finishReason = finishReason,
    )
