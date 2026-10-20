package com.learnrun.core.data.stage.room

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.TypeConverters
import com.learnrun.core.data.db.Converters
import java.time.LocalDate

/** 같은 주에 같은 run을 다시 받아도 한 번만 센다. 부모 안내와 연결 기록은 삭제하지 않는다. */
@Entity(
    tableName = "weekly_run_guide_runs",
    primaryKeys = ["user_id", "week_start", "run_id"],
    foreignKeys = [
        ForeignKey(
            entity = WeeklyRunGuideEntity::class,
            parentColumns = ["user_id", "week_start"],
            childColumns = ["user_id", "week_start"],
            onDelete = ForeignKey.NO_ACTION,
            onUpdate = ForeignKey.NO_ACTION,
        ),
    ],
)
@TypeConverters(Converters::class)
data class WeeklyRunGuideRunEntity(
    @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "week_start") val weekStart: LocalDate,
    @ColumnInfo(name = "run_id") val runId: String,
)
