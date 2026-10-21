package com.learnrun.core.data.stage.room

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.TypeConverters
import com.learnrun.core.data.db.Converters
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** 004 data-model §6. 월요일 평가 중복을 막는 로컬 상태이며 동기화하지 않는다. */
@Entity(tableName = "stage_rule_cursor")
@TypeConverters(Converters::class)
data class StageRuleCursorEntity(
    @PrimaryKey @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "last_evaluated_at") val lastEvaluatedAt: Instant,
    @ColumnInfo(name = "last_evaluated_week") val lastEvaluatedWeek: LocalDate,
    @ColumnInfo(name = "zone_id") val zoneId: ZoneId,
)
