package com.learnrun.core.data.records

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey
import com.learnrun.core.data.db.entity.run.RunEntity
import com.learnrun.core.domain.records.ViewOrigin
import java.time.Instant

/** 기기별 최초 열람. 소유 계정은 runs FK를 통해 확인한다. */
@Entity(
    tableName = "run_result_views",
    foreignKeys = [ForeignKey(RunEntity::class, ["id"], ["run_id"], onDelete = ForeignKey.CASCADE)],
)
data class RunResultViewEntity(
    @PrimaryKey @ColumnInfo(name = "run_id") val runId: String,
    @ColumnInfo(name = "first_viewed_at") val firstViewedAt: Instant,
    @ColumnInfo(name = "origin") val origin: ViewOrigin,
)
