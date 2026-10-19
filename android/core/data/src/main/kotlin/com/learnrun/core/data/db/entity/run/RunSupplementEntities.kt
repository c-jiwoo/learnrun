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
import com.learnrun.core.domain.model.run.IntervalAdjustmentReason
import com.learnrun.core.domain.model.run.IntervalExcludedReason
import com.learnrun.core.domain.model.run.IntervalKind
import com.learnrun.core.domain.model.run.IntervalSource
import com.learnrun.core.domain.model.run.IntervalVariant
import com.learnrun.core.domain.model.run.SensitiveReason
import com.learnrun.core.domain.model.run.WeightSource
import java.time.Instant

// run 신호·보충 하위 표. 1:1 표는 run_id가 PK이고 행이 없으면 값이 null이다.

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

@Entity(
    tableName = "run_intervals",
    primaryKeys = ["run_id", "interval_index"],
    foreignKeys = [ForeignKey(RunEntity::class, ["id"], ["run_id"], onDelete = ForeignKey.CASCADE)],
)
data class RunIntervalEntity(
    @ColumnInfo(name = "run_id") val runId: String,
    @ColumnInfo(name = "interval_index") val index: Int,
    @ColumnInfo(name = "kind") val kind: IntervalKind,
    @ColumnInfo(name = "planned_ms") val plannedMs: Long,
    @Embedded(prefix = "target_pace_") val targetPace: PaceRangeColumns?,
    @ColumnInfo(name = "target_heart_rate_min") val targetHeartRateMin: Int?,
    @ColumnInfo(name = "target_heart_rate_max") val targetHeartRateMax: Int?,
    @ColumnInfo(name = "adjusted") val adjusted: Boolean,
    @Embedded(prefix = "original_target_pace_") val originalTargetPace: PaceRangeColumns?,
    @ColumnInfo(name = "started_at") val startedAt: Instant?,
    @ColumnInfo(name = "ended_at") val endedAt: Instant?,
    @ColumnInfo(name = "moving_ms") val movingMs: Long?,
    @ColumnInfo(name = "average_pace_sec_per_km") val averagePaceSecPerKm: Double?,
    @ColumnInfo(name = "in_range_time_ratio") val inRangeTimeRatio: Double?,
    @ColumnInfo(name = "in_heart_rate_range_ratio") val inHeartRateRangeRatio: Double?,
    @ColumnInfo(name = "excluded") val excluded: Boolean,
    @ColumnInfo(name = "excluded_reason") val excludedReason: IntervalExcludedReason?,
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

/** 1.1.0 IntervalSummary(data-model 17절). adjustments는 run_interval_adjustments에 있다. */
@Entity(
    tableName = "run_interval_summaries",
    foreignKeys = [ForeignKey(RunEntity::class, ["id"], ["run_id"], onDelete = ForeignKey.CASCADE)],
)
data class RunIntervalSummaryEntity(
    @PrimaryKey @ColumnInfo(name = "run_id") val runId: String,
    @ColumnInfo(name = "variant") val variant: IntervalVariant,
    @ColumnInfo(name = "source") val source: IntervalSource,
    @Embedded(prefix = "stage_target_pace_") val stageTargetPace: PaceRangeColumns,
    @ColumnInfo(name = "max_heart_rate") val maxHeartRate: Int?,
    @ColumnInfo(name = "max_heart_rate_estimated") val maxHeartRateEstimated: Boolean?,
    @ColumnInfo(name = "planned_work_segments") val plannedWorkSegments: Int,
    @ColumnInfo(name = "finished_work_segments") val finishedWorkSegments: Int,
    @ColumnInfo(name = "completed") val completed: Boolean?,
    @ColumnInfo(name = "fast_average_ratio") val fastAverageRatio: Double?,
    @ColumnInfo(name = "recovery_average_ratio") val recoveryAverageRatio: Double?,
    @ColumnInfo(name = "judgeable") val judgeable: Boolean?,
    @ColumnInfo(name = "passed") val passed: Boolean?,
    @ColumnInfo(name = "adjustment_count") val adjustmentCount: Int,
    @ColumnInfo(name = "finish_suggested_at") val finishSuggestedAt: Instant?,
    @ColumnInfo(name = "rule_version") val ruleVersion: String,
)

/** 1.1.0 IntervalAdjustment. 시각 순 목록이라 저장 순서를 둔다. */
@Entity(
    tableName = "run_interval_adjustments",
    primaryKeys = ["run_id", "position"],
    foreignKeys = [ForeignKey(RunEntity::class, ["id"], ["run_id"], onDelete = ForeignKey.CASCADE)],
)
data class RunIntervalAdjustmentEntity(
    @ColumnInfo(name = "run_id") val runId: String,
    @ColumnInfo(name = "position") val position: Int,
    @ColumnInfo(name = "at") val at: Instant,
    @ColumnInfo(name = "reason") val reason: IntervalAdjustmentReason,
    @ColumnInfo(name = "signal_id") val signalId: String,
    @ColumnInfo(name = "segment_index") val segmentIndex: Int,
    @Embedded(prefix = "from_pace_") val fromPace: PaceRangeColumns?,
    @Embedded(prefix = "to_pace_") val toPace: PaceRangeColumns?,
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
