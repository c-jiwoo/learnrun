package com.learnrun.core.data.records

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.learnrun.core.data.db.entity.run.RunEntity
import com.learnrun.core.domain.model.run.SyncState
import java.time.Instant

@Entity(
    tableName = "distance_milestones",
    indices = [Index(value = ["user_id", "target_key"], unique = true), Index(value = ["run_id"])],
    foreignKeys = [ForeignKey(entity = RunEntity::class, parentColumns = ["id"], childColumns = ["run_id"], onDelete = ForeignKey.CASCADE)],
)
data class DistanceMilestoneEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "target_key") val targetKey: String,
    @ColumnInfo(name = "catalog_version") val catalogVersion: String,
    @ColumnInfo(name = "run_id") val runId: String,
    @ColumnInfo(name = "cumulative_before_meters") val cumulativeBeforeMeters: Double,
    @ColumnInfo(name = "cumulative_after_meters") val cumulativeAfterMeters: Double,
    @ColumnInfo(name = "reached_at") val reachedAt: Instant,
    @ColumnInfo(name = "celebrated_at") val celebratedAt: Instant?,
    val revision: Long?,
    @ColumnInfo(name = "updated_at") val updatedAt: Instant?,
    @ColumnInfo(name = "change_seq") val changeSeq: Long?,
    @ColumnInfo(name = "sync_state") val syncState: SyncState,
)

/** 대상이 없던 완료도 처리 표시를 남겨 재전송 때 늘어난 누적 거리로 재평가하지 않는다. */
@Entity(
    tableName = "milestone_completions",
    foreignKeys = [ForeignKey(entity = RunEntity::class, parentColumns = ["id"], childColumns = ["run_id"], onDelete = ForeignKey.CASCADE)],
)
data class MilestoneCompletionEntity(
    @PrimaryKey @ColumnInfo(name = "run_id") val runId: String,
)
