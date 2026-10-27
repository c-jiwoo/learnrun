package com.learnrun.core.data.records

import androidx.room.ColumnInfo
import androidx.room.Entity
import java.time.Instant
import java.time.LocalDate

@Entity(tableName = "weight_pace_notices", primaryKeys = ["user_id", "belonging_week"])
data class WeightPaceNoticeEntity(
    @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "belonging_week") val belongingWeek: LocalDate,
    @ColumnInfo(name = "shown_at") val shownAt: Instant,
    @ColumnInfo(name = "loss_kg") val lossKg: Double,
)
