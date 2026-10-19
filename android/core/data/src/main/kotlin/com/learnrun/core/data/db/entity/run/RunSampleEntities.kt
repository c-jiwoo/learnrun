package com.learnrun.core.data.db.entity.run

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.HeartRateSource
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.TrackSegmentKind
import java.time.Instant

// run 시계열 하위 표. seq·index가 있는 표는 그 값으로, 없는 표는 저장 순서(position)로 정렬한다.

@Entity(
    tableName = "run_route_points",
    primaryKeys = ["run_id", "seq"],
    foreignKeys = [ForeignKey(RunEntity::class, ["id"], ["run_id"], onDelete = ForeignKey.CASCADE)],
)
data class RunRoutePointEntity(
    @ColumnInfo(name = "run_id") val runId: String,
    @ColumnInfo(name = "seq") val seq: Int,
    @ColumnInfo(name = "at") val at: Instant,
    @ColumnInfo(name = "latitude") val latitude: Double,
    @ColumnInfo(name = "longitude") val longitude: Double,
    @ColumnInfo(name = "altitude_meters") val altitudeMeters: Double?,
    @ColumnInfo(name = "accuracy_meters") val accuracyMeters: Double,
)

/** splits와 gapSplits를 한 표에 두고 kind로 나눈다. */
enum class SplitKind {
    SPLIT,
    GAP,
}

@Entity(
    tableName = "run_splits",
    primaryKeys = ["run_id", "kind", "split_index"],
    foreignKeys = [ForeignKey(RunEntity::class, ["id"], ["run_id"], onDelete = ForeignKey.CASCADE)],
)
data class RunSplitEntity(
    @ColumnInfo(name = "run_id") val runId: String,
    @ColumnInfo(name = "kind") val kind: SplitKind,
    @ColumnInfo(name = "split_index") val index: Int,
    @ColumnInfo(name = "distance_meters") val distanceMeters: Double,
    @ColumnInfo(name = "moving_ms") val movingMs: Long,
    @ColumnInfo(name = "pace_sec_per_km") val paceSecPerKm: Double?,
)

@Entity(
    tableName = "run_cadence_samples",
    primaryKeys = ["run_id", "seq"],
    foreignKeys = [ForeignKey(RunEntity::class, ["id"], ["run_id"], onDelete = ForeignKey.CASCADE)],
)
data class RunCadenceSampleEntity(
    @ColumnInfo(name = "run_id") val runId: String,
    @ColumnInfo(name = "seq") val seq: Int,
    @ColumnInfo(name = "at") val at: Instant,
    @ColumnInfo(name = "spm") val spm: Double,
    @ColumnInfo(name = "source") val source: CadenceSource,
)

@Entity(
    tableName = "run_heart_rate_samples",
    primaryKeys = ["run_id", "seq"],
    foreignKeys = [ForeignKey(RunEntity::class, ["id"], ["run_id"], onDelete = ForeignKey.CASCADE)],
)
data class RunHeartRateSampleEntity(
    @ColumnInfo(name = "run_id") val runId: String,
    @ColumnInfo(name = "seq") val seq: Int,
    @ColumnInfo(name = "at") val at: Instant,
    @ColumnInfo(name = "bpm") val bpm: Int,
    @ColumnInfo(name = "trusted") val trusted: Boolean,
    @ColumnInfo(name = "source") val source: HeartRateSource,
)

@Entity(
    tableName = "run_pauses",
    primaryKeys = ["run_id", "position"],
    foreignKeys = [ForeignKey(RunEntity::class, ["id"], ["run_id"], onDelete = ForeignKey.CASCADE)],
)
data class RunPauseEntity(
    @ColumnInfo(name = "run_id") val runId: String,
    @ColumnInfo(name = "position") val position: Int,
    @ColumnInfo(name = "started_at") val startedAt: Instant,
    @ColumnInfo(name = "ended_at") val endedAt: Instant?,
    @ColumnInfo(name = "kind") val kind: PauseKind,
)

@Entity(
    tableName = "run_weather",
    primaryKeys = ["run_id", "position"],
    foreignKeys = [ForeignKey(RunEntity::class, ["id"], ["run_id"], onDelete = ForeignKey.CASCADE)],
)
data class RunWeatherEntity(
    @ColumnInfo(name = "run_id") val runId: String,
    @ColumnInfo(name = "position") val position: Int,
    @ColumnInfo(name = "at") val at: Instant,
    @ColumnInfo(name = "wind_speed_mps") val windSpeedMps: Double,
    @ColumnInfo(name = "wind_direction_degrees") val windDirectionDegrees: Double,
)

/** 1.1.0 TrackSegment(data-model 17절). 006만 쓴다. */
@Entity(
    tableName = "run_segments",
    primaryKeys = ["run_id", "seq"],
    foreignKeys = [ForeignKey(RunEntity::class, ["id"], ["run_id"], onDelete = ForeignKey.CASCADE)],
)
data class RunSegmentEntity(
    @ColumnInfo(name = "run_id") val runId: String,
    @ColumnInfo(name = "seq") val seq: Int,
    @ColumnInfo(name = "kind") val kind: TrackSegmentKind,
    @ColumnInfo(name = "started_at") val startedAt: Instant,
    @ColumnInfo(name = "ended_at") val endedAt: Instant?,
    @ColumnInfo(name = "heading_degrees") val headingDegrees: Double?,
    @ColumnInfo(name = "headwind_mps") val headwindMps: Double?,
    @ColumnInfo(name = "announced") val announced: Boolean,
)
