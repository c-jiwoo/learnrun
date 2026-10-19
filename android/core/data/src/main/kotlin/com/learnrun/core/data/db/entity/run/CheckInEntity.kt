package com.learnrun.core.data.db.entity.run

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey
import java.time.Instant

/** data-model 12절. pain_areas가 null이면 1.0.0 기록이라 pain_area를 한 항목 목록으로 읽는다. */
@Entity(
    tableName = "check_ins",
    foreignKeys = [ForeignKey(RunEntity::class, ["id"], ["run_id"], onDelete = ForeignKey.CASCADE)],
)
data class CheckInEntity(
    @PrimaryKey @ColumnInfo(name = "run_id") val runId: String,
    @ColumnInfo(name = "pain") val pain: Boolean,
    // 1.1.0부터 deprecated.
    @ColumnInfo(name = "pain_area") val painArea: String?,
    // 1.1.0.
    @ColumnInfo(name = "pain_areas") val painAreas: List<String>?,
    @ColumnInfo(name = "fatigue") val fatigue: Int,
    @ColumnInfo(name = "recorded_at") val recordedAt: Instant,
)
