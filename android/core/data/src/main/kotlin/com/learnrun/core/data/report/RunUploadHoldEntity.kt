package com.learnrun.core.data.report

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey
import com.learnrun.core.data.db.entity.run.RunEntity
import java.time.Instant

/**
 * 009 짧은 기록 전송 보류(data-model 5절 `UploadHold`). 로컬 전용이라 서버로 보내지 않는다.
 * 행이 있으면 001 sync가 그 run의 `START`를 뺀 영역 outbox 행을 보내지 않는다. run 행이 지워지면 같이 지워진다.
 */
@Entity(
    tableName = "run_upload_holds",
    foreignKeys = [ForeignKey(RunEntity::class, ["id"], ["run_id"], onDelete = ForeignKey.CASCADE)],
)
data class RunUploadHoldEntity(
    @PrimaryKey @ColumnInfo(name = "run_id") val runId: String,
    // 006 종료 저장 시각. 종료 tracking과 같은 트랜잭션에서 넣는다.
    @ColumnInfo(name = "held_at") val heldAt: Instant,
)
