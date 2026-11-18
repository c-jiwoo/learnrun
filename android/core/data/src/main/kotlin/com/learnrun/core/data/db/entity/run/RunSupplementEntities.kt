package com.learnrun.core.data.db.entity.run

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey
import com.learnrun.core.data.db.entity.PaceRangeColumns
import com.learnrun.core.domain.model.run.ElevationPoint
import com.learnrun.core.domain.model.run.FatigueNotEvaluatedReason
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.model.run.HrLimitSource
import com.learnrun.core.domain.model.run.SensitiveReason
import com.learnrun.core.domain.model.run.WeightSource
import java.time.Instant

// run 신호·보충 하위 표. 1:1 표는 run_id가 PK이고 행이 없으면 값이 null이다.

@Entity(
    tableName = "run_fixed_time_distance_measurements",
    foreignKeys = [ForeignKey(RunEntity::class, ["id"], ["run_id"], onDelete = ForeignKey.CASCADE)],
)
data class RunFixedTimeDistanceMeasurementEntity(
    @PrimaryKey @ColumnInfo(name = "run_id") val runId: String,
    @ColumnInfo(name = "fixed_duration_ms") val fixedDurationMs: Long,
    @ColumnInfo(name = "distance_meters") val distanceMeters: Double,
    @ColumnInfo(name = "reached_at") val reachedAt: Instant,
    @ColumnInfo(name = "calculated_at") val calculatedAt: Instant,
    @ColumnInfo(name = "rule_version") val ruleVersion: String,
)

@Entity(
    tableName = "run_signals",
    primaryKeys = ["run_id", "id"],
    foreignKeys = [ForeignKey(RunEntity::class, ["id"], ["run_id"], onDelete = ForeignKey.CASCADE)],
)
data class RunSignalEntity(
    @ColumnInfo(name = "run_id") val runId: String,
    @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "position") val position: Int,
    @ColumnInfo(name = "kind") val kind: FatigueSignalKind,
    @ColumnInfo(name = "started_at") val startedAt: Instant,
    @ColumnInfo(name = "ended_at") val endedAt: Instant?,
    @ColumnInfo(name = "causes") val causes: List<String>,
    @ColumnInfo(name = "evidence") val evidence: Map<String, Double>,
    @ColumnInfo(name = "sensitive") val sensitive: Boolean,
    @ColumnInfo(name = "spoken") val spoken: Boolean,
    @ColumnInfo(name = "rule_version") val ruleVersion: String,
)

@Entity(
    tableName = "run_voice_logs",
    primaryKeys = ["run_id", "position"],
    foreignKeys = [ForeignKey(RunEntity::class, ["id"], ["run_id"], onDelete = ForeignKey.CASCADE)],
)
data class RunVoiceLogEntity(
    @ColumnInfo(name = "run_id") val runId: String,
    @ColumnInfo(name = "position") val position: Int,
    @ColumnInfo(name = "at") val at: Instant,
    @ColumnInfo(name = "phrase_key") val phraseKey: String,
    @ColumnInfo(name = "text") val text: String,
    @ColumnInfo(name = "trigger_signal_id") val triggerSignalId: String?,
    @ColumnInfo(name = "metronome_requested") val metronomeRequested: Boolean,
    @ColumnInfo(name = "rule_version") val ruleVersion: String,
)

/** data-model 7절. 계산할 수 없으면 행이 없다. */
@Entity(
    tableName = "run_calorie_estimates",
    foreignKeys = [ForeignKey(RunEntity::class, ["id"], ["run_id"], onDelete = ForeignKey.CASCADE)],
)
data class RunCalorieEstimateEntity(
    @PrimaryKey @ColumnInfo(name = "run_id") val runId: String,
    @ColumnInfo(name = "weight_kg") val weightKg: Double,
    @ColumnInfo(name = "weight_source") val weightSource: WeightSource,
    @ColumnInfo(name = "moving_ms") val movingMs: Long,
    @ColumnInfo(name = "pace_sec_per_km") val paceSecPerKm: Double?,
    @ColumnInfo(name = "met_version") val metVersion: String,
    @ColumnInfo(name = "calories_kcal") val caloriesKcal: Double,
    @ColumnInfo(name = "calculated_at") val calculatedAt: Instant,
)

/** data-model 8절. 미완주면 행이 없다. */
@Entity(
    tableName = "run_target_distance_measurements",
    foreignKeys = [ForeignKey(RunEntity::class, ["id"], ["run_id"], onDelete = ForeignKey.CASCADE)],
)
data class RunTargetDistanceMeasurementEntity(
    @PrimaryKey @ColumnInfo(name = "run_id") val runId: String,
    @ColumnInfo(name = "target_distance_meters") val targetDistanceMeters: Double,
    @ColumnInfo(name = "moving_ms") val movingMs: Long,
    @ColumnInfo(name = "reached_at") val reachedAt: Instant,
    @ColumnInfo(name = "calculated_at") val calculatedAt: Instant,
    @ColumnInfo(name = "rule_version") val ruleVersion: String,
)

/** 1.1.0 FatigueEvaluation(data-model 17절). */
@Entity(
    tableName = "run_fatigue_evaluations",
    foreignKeys = [ForeignKey(RunEntity::class, ["id"], ["run_id"], onDelete = ForeignKey.CASCADE)],
)
data class RunFatigueEvaluationEntity(
    @PrimaryKey @ColumnInfo(name = "run_id") val runId: String,
    @ColumnInfo(name = "rule_version") val ruleVersion: String,
    @ColumnInfo(name = "evaluated") val evaluated: Boolean,
    @ColumnInfo(name = "not_evaluated_reason") val notEvaluatedReason: FatigueNotEvaluatedReason?,
    @ColumnInfo(name = "sensitive") val sensitive: Boolean,
    @ColumnInfo(name = "sensitive_reasons") val sensitiveReasons: Set<SensitiveReason>,
    @ColumnInfo(name = "cadence_available") val cadenceAvailable: Boolean,
    @ColumnInfo(name = "gap_available") val gapAvailable: Boolean,
    @ColumnInfo(name = "hr_limit_bpm") val hrLimitBpm: Int?,
    @ColumnInfo(name = "hr_limit_source") val hrLimitSource: HrLimitSource?,
    @ColumnInfo(name = "decoupling_pct") val decouplingPct: Double?,
    @ColumnInfo(name = "drift_detected") val driftDetected: Boolean?,
    @ColumnInfo(name = "overload_total_ms") val overloadTotalMs: Long?,
    @ColumnInfo(name = "live_evaluated") val liveEvaluated: Boolean,
    @ColumnInfo(name = "evaluated_at") val evaluatedAt: Instant,
)

/** 1.1.0 ElevationProfile. 점 목록(최대 4,000개)은 JSON TEXT 한 열에 둔다. */
@Entity(
    tableName = "run_elevation_profiles",
    foreignKeys = [ForeignKey(RunEntity::class, ["id"], ["run_id"], onDelete = ForeignKey.CASCADE)],
)
data class RunElevationProfileEntity(
    @PrimaryKey @ColumnInfo(name = "run_id") val runId: String,
    @ColumnInfo(name = "dataset") val dataset: String,
    @ColumnInfo(name = "points") val points: List<ElevationPoint>,
    @ColumnInfo(name = "fetched_at") val fetchedAt: Instant,
)
