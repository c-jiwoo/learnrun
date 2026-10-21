package com.learnrun.core.data.stage.room

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import com.learnrun.core.data.db.Converters
import com.learnrun.core.data.db.mapper.toId
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** 004 data-model §2. 완료 수는 별도 열 없이 인정 run ID 집합에서 구한다. */
@Entity(tableName = "weekly_run_guides", primaryKeys = ["user_id", "week_start"])
@TypeConverters(Converters::class, WeeklyRunGuideConverters::class)
data class WeeklyRunGuideEntity(
    @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "week_start") val weekStart: LocalDate,
    @ColumnInfo(name = "zone_id") val zoneId: ZoneId,
    @ColumnInfo(name = "weekly_frequency") val weeklyFrequency: Int,
    @ColumnInfo(name = "axis") val axis: Axis,
    @ColumnInfo(name = "slot_kinds") val slotKinds: List<RunSlotKind>,
    @ColumnInfo(name = "lower_stage_suggested_at") val lowerStageSuggestedAt: Instant?,
    @ColumnInfo(name = "created_at") val createdAt: Instant,
    @ColumnInfo(name = "revision") val revision: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Instant,
)

data class WeeklyRunGuideAggregate(
    val guide: WeeklyRunGuideEntity,
    val recognizedRunIds: Set<String>,
) {
    val completedRuns: Int get() = recognizedRunIds.size

    fun toDomain(): WeeklyRunGuide =
        WeeklyRunGuide(
            userId = guide.userId.toId(),
            weekStart = guide.weekStart,
            zoneId = guide.zoneId,
            weeklyFrequency = guide.weeklyFrequency,
            axis = guide.axis,
            slotKinds = guide.slotKinds,
            recognizedRunIds =
                recognizedRunIds
                    .map { it.toId() }
                    .toSet(),
            lowerStageSuggestedAt = guide.lowerStageSuggestedAt,
            createdAt = guide.createdAt,
            revision = guide.revision,
            updatedAt = guide.updatedAt,
        )
}

/** 복합 키로 LEFT JOIN한 한 행. 인정 기록이 없는 주도 안내 행은 남는다. */
data class WeeklyRunGuideRow(
    @Embedded val guide: WeeklyRunGuideEntity,
    @ColumnInfo(name = "recognized_run_id") val recognizedRunId: String?,
)

fun WeeklyRunGuide.toEntity(): WeeklyRunGuideAggregate =
    WeeklyRunGuideAggregate(
        guide =
            WeeklyRunGuideEntity(
                userId = userId.toString(),
                weekStart = weekStart,
                zoneId = zoneId,
                weeklyFrequency = weeklyFrequency,
                axis = axis,
                slotKinds = slotKinds,
                lowerStageSuggestedAt = lowerStageSuggestedAt,
                createdAt = createdAt,
                revision = revision,
                updatedAt = updatedAt,
            ),
        recognizedRunIds =
            recognizedRunIds
                .map { it.toString() }
                .toSet(),
    )

class WeeklyRunGuideConverters {
    @TypeConverter
    fun slotKindsToText(value: List<RunSlotKind>?): String? = value?.let { Json.encodeToString(it.map { kind -> kind.name }) }

    @TypeConverter
    fun textToSlotKinds(value: String?): List<RunSlotKind>? =
        value?.let {
            Json
                .decodeFromString<List<String>>(it)
                .map(RunSlotKind::valueOf)
        }
}
