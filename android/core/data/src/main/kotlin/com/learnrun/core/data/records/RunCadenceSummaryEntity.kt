package com.learnrun.core.data.records

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey
import com.learnrun.core.data.db.entity.run.RunEntity

/** 원본에서 다시 만들 수 있는 요약. 계정 소속은 FK로 연결된 runs.user_id를 따른다. */
@Entity(
    tableName = "run_cadence_summaries",
    foreignKeys = [ForeignKey(RunEntity::class, ["id"], ["run_id"], onDelete = ForeignKey.CASCADE)],
)
data class RunCadenceSummaryEntity(
    @PrimaryKey @ColumnInfo(name = "run_id") val runId: String,
    @ColumnInfo(name = "avg_spm") val avgSpm: Double,
    @ColumnInfo(name = "valid_ms") val validMs: Long,
    @ColumnInfo(name = "tracking_revision") val trackingRevision: Long,
    // 001은 서버 revision과 로컬 revision을 따로 관리한다. max 하나로 합치면 변경을 놓칠 수 있다.
    @ColumnInfo(name = "tracking_local_revision") val trackingLocalRevision: Long,
)
