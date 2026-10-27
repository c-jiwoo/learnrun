package com.learnrun.core.data.db.entity.run

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey
import com.learnrun.core.domain.port.CompletionOrigin

/** 완료 저장과 함께 남기는 기기 전용 출처. 서버 재수신으로 처음 출처를 바꾸지 않는다. */
@Entity(
    tableName = "run_completion_origins",
    foreignKeys = [ForeignKey(RunEntity::class, ["id"], ["run_id"], onDelete = ForeignKey.CASCADE)],
)
data class RunCompletionOriginEntity(
    @PrimaryKey @ColumnInfo(name = "run_id") val runId: String,
    @ColumnInfo(name = "origin") val origin: CompletionOrigin,
)
