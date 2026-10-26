package com.learnrun.core.data.records

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.records.WeightEntryPoint
import com.learnrun.core.domain.records.WeightRecord
import com.learnrun.core.domain.records.WeightRecordSource
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** 계정 DB와 함께 삭제되는 append-only 원본. 달리기 시작 snapshot에는 쓰지 않는다. */
@Entity(
    tableName = "weight_records",
    indices = [Index(value = ["user_id", "source", "external_record_id"], unique = true)],
)
data class WeightRecordEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "measured_at") val measuredAt: Instant,
    @ColumnInfo(name = "zone_id") val zoneId: ZoneId,
    @ColumnInfo(name = "local_date") val localDate: LocalDate,
    @ColumnInfo(name = "weight_kg") val weightKg: Double,
    @ColumnInfo(name = "source") val source: WeightRecordSource,
    @ColumnInfo(name = "entry_point") val entryPoint: WeightEntryPoint?,
    @ColumnInfo(name = "external_record_id") val externalRecordId: String?,
    @ColumnInfo(name = "created_at") val createdAt: Instant,
    @ColumnInfo(name = "revision") val revision: Long?,
    @ColumnInfo(name = "updated_at") val updatedAt: Instant?,
    @ColumnInfo(name = "change_seq") val changeSeq: Long?,
    @ColumnInfo(name = "sync_state") val syncState: SyncState,
) {
    fun toDomain(): WeightRecord =
        WeightRecord(
            Id(UUID.fromString(id)),
            Id(UUID.fromString(userId)),
            measuredAt,
            zoneId,
            localDate,
            weightKg,
            source,
            entryPoint,
            externalRecordId,
            createdAt,
            revision,
            updatedAt,
            changeSeq,
            syncState,
        )
}
